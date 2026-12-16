import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent, within } from '@testing-library/react';
import TorosExternosTab from './TorosExternosTab';
import { crearExterno, editarExterno, getExternos, getIndividuos, type Externo } from '../api/genealogiaApi';

vi.mock('../api/genealogiaApi', async () => {
  const actual = await vi.importActual<typeof import('../api/genealogiaApi')>('../api/genealogiaApi');
  return { ...actual, getExternos: vi.fn(), crearExterno: vi.fn(), editarExterno: vi.fn(), getIndividuos: vi.fn() };
});

const mockGetExternos = vi.mocked(getExternos);

const patriarca: Externo = {
  id: 1, nombre: 'Patriarca', codigoNaab: '7HO05001', registro: null, sexo: 'MACHO', raza: 'Holando',
  fechaNacimiento: '2003-04-02', disponibleServicio: false, madre: null, padre: null,
};
const faro: Externo = {
  ...patriarca, id: 3, nombre: 'Faro', codigoNaab: '7HO11010', fechaNacimiento: '2010-03-20', disponibleServicio: true,
  padre: { individuoId: 1, animalId: null, nombre: 'Patriarca (7HO05001)', sexo: 'MACHO', activo: null },
};
const madreIa: Externo = { ...patriarca, id: 9, nombre: 'Madre IA', codigoNaab: null, sexo: 'HEMBRA' };

describe('TorosExternosTab', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockGetExternos.mockResolvedValue([faro, patriarca, madreIa]);
    vi.mocked(getIndividuos).mockResolvedValue([]);
  });

  it('lista solo los machos, con su código NAAB y su padre', async () => {
    render(<TorosExternosTab establecimientoId={7} rol="CAMPERO" onCambio={() => {}} />);

    const tabla = await screen.findByRole('table', { name: 'Toros externos' });
    expect(within(tabla).getByText('7HO11010')).toBeInTheDocument();
    expect(within(tabla).getByText('Patriarca (7HO05001)')).toBeInTheDocument();
    expect(within(tabla).queryByText('Madre IA')).not.toBeInTheDocument();
  });

  it('el campero lo ve de solo lectura', async () => {
    render(<TorosExternosTab establecimientoId={7} rol="CAMPERO" onCambio={() => {}} />);
    await screen.findByRole('table', { name: 'Toros externos' });

    expect(screen.queryByRole('button', { name: /Registrar toro/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Editar/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument();
    expect(screen.getAllByText('Sí')).toHaveLength(1);
  });

  it('apagar "disponible" guarda el externo entero con disponibleServicio=false y avisa el cambio', async () => {
    vi.mocked(editarExterno).mockResolvedValue({ ...faro, disponibleServicio: false });
    const onCambio = vi.fn();
    render(<TorosExternosTab establecimientoId={7} rol="VETERINARIO" onCambio={onCambio} />);

    fireEvent.click(await screen.findByRole('checkbox', { name: 'Disponible para servicio: Faro' }));

    await vi.waitFor(() => expect(onCambio).toHaveBeenCalled());
    expect(editarExterno).toHaveBeenCalledWith(3, {
      nombre: 'Faro', codigoNaab: '7HO11010', registro: null, sexo: 'MACHO', raza: 'Holando',
      fechaNacimiento: '2010-03-20', madreId: null, padreId: 1, disponibleServicio: false,
    });
  });

  it('el switch cambia al clic y vuelve atrás si no se pudo guardar', async () => {
    let fallar!: (e: Error) => void;
    vi.mocked(editarExterno).mockReturnValue(new Promise((_, rej) => { fallar = rej; }));
    const onCambio = vi.fn();
    render(<TorosExternosTab establecimientoId={7} rol="PRODUCTOR" onCambio={onCambio} />);

    const sw = await screen.findByRole('checkbox', { name: 'Disponible para servicio: Faro' });
    expect(sw).toBeChecked();
    fireEvent.click(sw);
    expect(sw).not.toBeChecked();

    fallar(new Error('caída'));
    await vi.waitFor(() => expect(sw).toBeChecked());
    expect(await screen.findByRole('alert')).toBeInTheDocument();
    expect(onCambio).not.toHaveBeenCalled();
  });

  it('el productor registra un toro de IA por nombre y NAAB', async () => {
    vi.mocked(crearExterno).mockResolvedValue({ ...patriarca, id: 20, nombre: 'Nuevo', codigoNaab: '1HO1' });
    const onCambio = vi.fn();
    render(<TorosExternosTab establecimientoId={7} rol="PRODUCTOR" onCambio={onCambio} />);
    await screen.findByRole('table', { name: 'Toros externos' });

    fireEvent.click(screen.getByRole('button', { name: /Registrar toro/ }));
    fireEvent.change(await screen.findByLabelText('Nombre*'), { target: { value: 'Nuevo' } });
    fireEvent.change(screen.getByLabelText('Código NAAB'), { target: { value: '1HO1' } });
    fireEvent.click(screen.getByLabelText('Disponible para servicio (hay semen)'));
    fireEvent.click(screen.getByRole('button', { name: 'Guardar' }));

    await vi.waitFor(() => expect(onCambio).toHaveBeenCalled());
    expect(crearExterno).toHaveBeenCalledWith(7, expect.objectContaining({
      nombre: 'Nuevo', codigoNaab: '1HO1', sexo: 'MACHO', disponibleServicio: true,
    }));
    expect(mockGetExternos).toHaveBeenCalledTimes(2);
  });
});
