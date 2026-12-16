import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent } from '@testing-library/react';
import ExternoFormModal from './ExternoFormModal';
import { crearExterno, editarExterno, getIndividuos, type Externo } from '../api/genealogiaApi';

vi.mock('../api/genealogiaApi', async () => {
  const actual = await vi.importActual<typeof import('../api/genealogiaApi')>('../api/genealogiaApi');
  return { ...actual, getIndividuos: vi.fn(), crearExterno: vi.fn(), editarExterno: vi.fn() };
});

const mockGetIndividuos = vi.mocked(getIndividuos);
const mockCrear = vi.mocked(crearExterno);
const mockEditar = vi.mocked(editarExterno);

const abuelo = { individuoId: 40, animalId: null, nombre: 'Abuelo (7HO1)', sexo: 'MACHO' as const, activo: null };
const toro: Externo = {
  id: 50, nombre: 'Toro IA', codigoNaab: '7HO2', registro: null, sexo: 'MACHO', raza: 'Holstein',
  fechaNacimiento: null, disponibleServicio: true, madre: null, padre: abuelo,
};

describe('ExternoFormModal', () => {
  beforeEach(() => {
    mockGetIndividuos.mockReset();
    mockCrear.mockReset();
    mockEditar.mockReset();
    mockGetIndividuos.mockImplementation(async (_est, sexo) => sexo === 'MACHO'
      ? [abuelo, { ...abuelo, individuoId: 50, nombre: 'Toro IA (7HO2)' }]
      : []);
  });

  it('registra un toro de IA con su padre, con el sexo fijado por el selector que lo abrió', async () => {
    mockCrear.mockResolvedValue(toro);
    const onSaved = vi.fn();

    render(<ExternoFormModal show establecimientoId={7} sexo="MACHO" onHide={() => {}} onSaved={onSaved} />);
    await screen.findByRole('option', { name: 'Abuelo (7HO1)' });
    expect(screen.getByLabelText('Sexo')).toBeDisabled();
    expect(screen.queryByRole('button', { name: 'Registrar externo' })).not.toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('Nombre*'), { target: { value: 'Toro IA' } });
    fireEvent.change(screen.getByLabelText('Código NAAB'), { target: { value: '7HO2' } });
    fireEvent.change(screen.getByLabelText('Padre'), { target: { value: '40' } });
    fireEvent.click(screen.getByLabelText('Disponible para servicio (hay semen)'));
    fireEvent.click(screen.getByRole('button', { name: 'Guardar' }));

    await vi.waitFor(() => expect(onSaved).toHaveBeenCalledWith(toro));
    expect(mockCrear).toHaveBeenCalledWith(7, {
      nombre: 'Toro IA', codigoNaab: '7HO2', registro: null, sexo: 'MACHO', raza: null,
      fechaNacimiento: null, madreId: null, padreId: 40, disponibleServicio: true,
    });
  });

  it('edita un externo: arranca de sus datos y no se ofrece como su propio padre', async () => {
    mockEditar.mockResolvedValue(toro);

    render(<ExternoFormModal show establecimientoId={7} externo={toro} onHide={() => {}} onSaved={() => {}} />);
    await screen.findByRole('option', { name: 'Abuelo (7HO1)' });
    expect(screen.getByLabelText('Nombre*')).toHaveValue('Toro IA');
    expect(screen.getByLabelText('Padre')).toHaveValue('40');
    expect(screen.queryByRole('option', { name: 'Toro IA (7HO2)' })).not.toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('Raza'), { target: { value: 'Jersey' } });
    fireEvent.click(screen.getByRole('button', { name: 'Guardar' }));

    await vi.waitFor(() => expect(mockEditar).toHaveBeenCalledWith(50, expect.objectContaining({
      nombre: 'Toro IA', codigoNaab: '7HO2', raza: 'Jersey', padreId: 40, disponibleServicio: true,
    })));
  });

  it('muestra el error del servidor (NAAB repetido) y no cierra', async () => {
    mockCrear.mockRejectedValue({ isAxiosError: true, response: { data: { message: 'Ya hay un individuo con el código NAAB 007HO2.' } } });
    const onSaved = vi.fn();

    render(<ExternoFormModal show establecimientoId={7} sexo="MACHO" onHide={() => {}} onSaved={onSaved} />);
    expect(screen.getByRole('button', { name: 'Guardar' })).toBeDisabled();
    fireEvent.change(screen.getByLabelText('Nombre*'), { target: { value: 'Otro' } });
    fireEvent.click(screen.getByRole('button', { name: 'Guardar' }));

    expect(await screen.findByText('Ya hay un individuo con el código NAAB 007HO2.')).toBeInTheDocument();
    expect(onSaved).not.toHaveBeenCalled();
  });
});
