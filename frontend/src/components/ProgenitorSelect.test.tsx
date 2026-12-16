import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent } from '@testing-library/react';
import ProgenitorSelect from './ProgenitorSelect';
import { crearExterno, getExternos, getIndividuos, type IndividuoResumen } from '../api/genealogiaApi';

vi.mock('../api/genealogiaApi', async () => {
  const actual = await vi.importActual<typeof import('../api/genealogiaApi')>('../api/genealogiaApi');
  return { ...actual, getIndividuos: vi.fn(), crearExterno: vi.fn(), getExternos: vi.fn() };
});

const mockGetIndividuos = vi.mocked(getIndividuos);
const mockCrear = vi.mocked(crearExterno);

const vaca = (individuoId: number, nombre: string, activo = true): IndividuoResumen =>
  ({ individuoId, animalId: individuoId + 100, nombre, sexo: 'HEMBRA', activo });

describe('ProgenitorSelect', () => {
  beforeEach(() => {
    mockGetIndividuos.mockReset();
    mockCrear.mockReset();
  });

  it('pide solo el sexo del progenitor, no se ofrece a sí mismo y marca las bajas', async () => {
    mockGetIndividuos.mockResolvedValue([vaca(1, 'A-1'), vaca(2, 'A-2 · Lola', false), vaca(3, 'YO')]);

    render(<ProgenitorSelect establecimientoId={7} rol="MADRE" value={null} onChange={() => {}} excluirIndividuoId={3} />);

    expect(await screen.findByRole('option', { name: 'A-2 · Lola (baja)' })).toBeInTheDocument();
    expect(mockGetIndividuos).toHaveBeenCalledWith(7, 'HEMBRA');
    expect(screen.getByRole('option', { name: 'A-1' })).toBeInTheDocument();
    expect(screen.queryByRole('option', { name: 'YO' })).not.toBeInTheDocument();
    expect(screen.getByRole('option', { name: 'Desconocida' })).toBeInTheDocument();
  });

  it('devuelve el individuoId elegido, y null para "Desconocido"', async () => {
    mockGetIndividuos.mockResolvedValue([{ ...vaca(5, 'T-5'), sexo: 'MACHO' }]);
    const onChange = vi.fn();

    render(<ProgenitorSelect establecimientoId={7} rol="PADRE" value={null} onChange={onChange} />);
    const select = await screen.findByLabelText('Padre');
    await screen.findByRole('option', { name: 'T-5' });
    expect(mockGetIndividuos).toHaveBeenCalledWith(7, 'MACHO');

    fireEvent.change(select, { target: { value: '5' } });
    expect(onChange).toHaveBeenLastCalledWith(5);
    fireEvent.change(select, { target: { value: '' } });
    expect(onChange).toHaveBeenLastCalledWith(null);
  });

  it('separa los del establecimiento de los externos', async () => {
    mockGetIndividuos.mockResolvedValue([vaca(1, 'A-1'), { individuoId: 9, animalId: null, nombre: 'Madre IA', sexo: 'HEMBRA', activo: null }]);

    render(<ProgenitorSelect establecimientoId={7} rol="MADRE" value={null} onChange={() => {}} />);

    expect(await screen.findByRole('group', { name: 'Externos' })).toContainElement(screen.getByRole('option', { name: 'Madre IA' }));
    expect(screen.getByRole('group', { name: 'Del establecimiento' })).toContainElement(screen.getByRole('option', { name: 'A-1' }));
  });

  it('registra un toro de IA sin salir del formulario y lo deja elegido', async () => {
    const toroIa: IndividuoResumen = { individuoId: 60, animalId: null, nombre: 'Toro IA (7HO2)', sexo: 'MACHO', activo: null };
    mockGetIndividuos.mockResolvedValueOnce([]).mockResolvedValue([toroIa]);
    mockCrear.mockResolvedValue({
      id: 60, nombre: 'Toro IA', codigoNaab: '7HO2', registro: null, sexo: 'MACHO', raza: null,
      fechaNacimiento: null, disponibleServicio: false, madre: null, padre: null,
    });
    const onChange = vi.fn();

    render(<ProgenitorSelect establecimientoId={7} rol="PADRE" value={null} onChange={onChange} />);
    fireEvent.click(await screen.findByRole('button', { name: 'Registrar externo' }));
    fireEvent.change(await screen.findByLabelText('Nombre*'), { target: { value: 'Toro IA' } });
    fireEvent.click(screen.getByRole('button', { name: 'Guardar' }));

    await vi.waitFor(() => expect(onChange).toHaveBeenLastCalledWith(60));
    expect(mockCrear).toHaveBeenCalledWith(7, expect.objectContaining({ nombre: 'Toro IA', sexo: 'MACHO' }));
    expect(await screen.findByRole('option', { name: 'Toro IA (7HO2)' })).toBeInTheDocument();
  });

  it('sin permiso de registrar no ofrece el botón', async () => {
    mockGetIndividuos.mockResolvedValue([]);
    render(<ProgenitorSelect establecimientoId={7} rol="PADRE" value={null} onChange={() => {}} permitirRegistrar={false} />);
    await vi.waitFor(() => expect(mockGetIndividuos).toHaveBeenCalled());
    expect(screen.queryByRole('button', { name: 'Registrar externo' })).not.toBeInTheDocument();
  });

  it('edita el externo elegido con el mismo modal', async () => {
    mockGetIndividuos.mockResolvedValue([{ individuoId: 60, animalId: null, nombre: 'Toro IA (7HO2)', sexo: 'MACHO', activo: null }]);
    vi.mocked(getExternos).mockResolvedValue([{
      id: 60, nombre: 'Toro IA', codigoNaab: '7HO2', registro: null, sexo: 'MACHO', raza: null,
      fechaNacimiento: null, disponibleServicio: true, madre: null, padre: null,
    }]);

    render(<ProgenitorSelect establecimientoId={7} rol="PADRE" value={60} onChange={() => {}} />);
    fireEvent.click(await screen.findByRole('button', { name: 'Editar externo' }));

    expect(await screen.findByLabelText('Nombre*')).toHaveValue('Toro IA');
    expect(screen.getByRole('dialog', { name: 'Editar externo' })).toBeInTheDocument();
  });
});
