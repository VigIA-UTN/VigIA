import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import ApareamientosPage from './ApareamientosPage';
import { editarExterno, getApareamiento, getApareamientos, getExternos, getIndividuos, type Apareamiento } from '../api/genealogiaApi';
import { useEstablecimientoStore } from '../store/establecimientoStore';
import { useAuthStore } from '../store/authStore';

vi.mock('../api/genealogiaApi', async () => {
  const actual = await vi.importActual<typeof import('../api/genealogiaApi')>('../api/genealogiaApi');
  return {
    ...actual, getApareamientos: vi.fn(), getApareamiento: vi.fn(), getIndividuos: vi.fn(), getExternos: vi.fn(),
    editarExterno: vi.fn(),
  };
});

const mockRanking = vi.mocked(getApareamientos);
const mockDetalle = vi.mocked(getApareamiento);

const toro = (individuoId: number, nombre: string, animalId: number | null) =>
  ({ individuoId, animalId, nombre, sexo: 'MACHO' as const, activo: animalId === null ? null : true });

const fila = (t: ReturnType<typeof toro>, coeficiente: number, veredicto: Apareamiento['veredicto'],
  relacion: string, pedigriIncompleto = false): Apareamiento => ({
  toro: t, coeficiente, veredicto, relacion, pedigriIncompleto, ancestrosComunes: null,
  completitudVaca: { conocidos: 12, posibles: 126 }, completitudToro: { conocidos: 6, posibles: 126 },
});

const ranking: Apareamiento[] = [
  fila(toro(5, 'Quijote (29HO15030)', null), 0, 'APTO', 'sin parentesco conocido', true),
  fila(toro(15, '717 · Bravo', 41), 0.01953125, 'APTO', 'como primos segundos'),
  fila(toro(16, 'Perla x', 42), 0.0390625, 'PRECAUCION', 'como medio primos hermanos'),
  fila(toro(3, 'Faro (7HO11010)', null), 0.125, 'EVITAR', 'como medio hermanos'),
];

const renderPagina = (url: string) => render(
  <MemoryRouter initialEntries={[url]}><ApareamientosPage /></MemoryRouter>);

describe('ApareamientosPage', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    useEstablecimientoStore.setState({ selectedId: 7 });
    useAuthStore.setState({ rol: 'PRODUCTOR' });
    vi.mocked(getIndividuos).mockResolvedValue([
      { individuoId: 30, animalId: 10, nombre: '104 · La Vaca Lola', sexo: 'HEMBRA', activo: true },
      { individuoId: 31, animalId: 11, nombre: '322 · Bonita', sexo: 'HEMBRA', activo: true },
      { individuoId: 32, animalId: 12, nombre: '062 · Princesa', sexo: 'HEMBRA', activo: false },
      { individuoId: 33, animalId: null, nombre: 'Madre IA', sexo: 'HEMBRA', activo: null },
    ]);
    mockRanking.mockResolvedValue(ranking);
  });

  it('con ?hembraId= muestra los toros en orden, con su veredicto y el aviso de pedigrí incompleto', async () => {
    renderPagina('/apareamientos?hembraId=11');

    const tabla = await screen.findByRole('table', { name: 'Toros candidatos' });
    expect(mockRanking).toHaveBeenCalledWith(11);
    expect(screen.getByLabelText('Vaca')).toHaveValue('11');
    const filas = within(tabla).getAllByRole('row').slice(1);
    expect(filas.map(f => within(f).getByRole('button').textContent)).toEqual(
      ['Quijote (29HO15030)', '717 · Bravo', 'Perla x', 'Faro (7HO11010)']);
    expect(within(filas[3]).getByText('Evitar')).toBeInTheDocument();
    expect(within(filas[3]).getByText('12,5 %')).toBeInTheDocument();
    expect(within(filas[2]).getByText('Precaución')).toBeInTheDocument();
    expect(within(filas[0]).getByText('Pedigrí incompleto')).toBeInTheDocument();
    expect(within(filas[1]).queryByText('Pedigrí incompleto')).not.toBeInTheDocument();
  });

  it('el selector ofrece solo las vacas del campo activas', async () => {
    renderPagina('/apareamientos');

    const selector = await screen.findByLabelText('Vaca');
    await screen.findByRole('option', { name: '104 · La Vaca Lola' });
    expect(screen.queryByRole('option', { name: /Princesa/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('option', { name: 'Madre IA' })).not.toBeInTheDocument();
    expect(getIndividuos).toHaveBeenCalledWith(7, 'HEMBRA');
    expect(mockRanking).not.toHaveBeenCalled();

    fireEvent.change(selector, { target: { value: '10' } });
    await vi.waitFor(() => expect(mockRanking).toHaveBeenCalledWith(10));
  });

  it('al elegir un toro muestra el detalle con los ancestros comunes', async () => {
    mockDetalle.mockResolvedValue({
      ...ranking[3],
      ancestrosComunes: [
        { individuo: { individuoId: 1, animalId: null, nombre: 'Patriarca (7HO05001)', sexo: 'MACHO', activo: null },
          generacionesVaca: 3, generacionesToro: 1 },
        { individuo: { individuoId: 7, animalId: 20, nombre: '034 · Reina', sexo: 'HEMBRA', activo: false },
          generacionesVaca: 2, generacionesToro: 2 },
      ],
    });
    renderPagina('/apareamientos?hembraId=11');
    await screen.findByRole('table', { name: 'Toros candidatos' });

    fireEvent.click(screen.getByRole('button', { name: 'Faro (7HO11010)' }));

    const detalle = await screen.findByRole('region', { name: 'Detalle del apareamiento' });
    expect(mockDetalle).toHaveBeenCalledWith(11, 3);
    expect(await within(detalle).findByText('Patriarca (7HO05001)')).toBeInTheDocument();
    expect(within(detalle).getByText(/3 gen\. de la vaca · 1 del toro/)).toBeInTheDocument();
    expect(within(detalle).getByRole('link', { name: /Reina/ })).toHaveAttribute('href', '/animales/20?tab=genealogia');
    expect(within(detalle).getByText('Equivale a medio hermanos')).toBeInTheDocument();
  });

  it('mientras carga el detalle, la tarjeta queda armada con skeletons en lugar de los datos', async () => {
    mockDetalle.mockReturnValue(new Promise(() => {}));
    renderPagina('/apareamientos?hembraId=11');
    await screen.findByRole('table', { name: 'Toros candidatos' });

    fireEvent.click(screen.getByRole('button', { name: 'Faro (7HO11010)' }));

    const detalle = screen.getByRole('region', { name: 'Detalle del apareamiento' });
    expect(within(detalle).getByRole('heading', { name: 'Faro (7HO11010)' })).toHaveAttribute('aria-busy', 'true');
    expect(within(detalle).getByText('Pedigrí conocido')).toBeInTheDocument();
    expect(within(detalle).queryByText('12,5 %')).not.toBeInTheDocument();
    expect(within(detalle).getByRole('list', { name: 'Cargando ancestros' })).toHaveAttribute('aria-busy', 'true');
  });

  it('mientras calcula el ranking, la tabla y los filtros quedan armados con skeletons', async () => {
    mockRanking.mockReturnValue(new Promise(() => {}));
    renderPagina('/apareamientos?hembraId=11');

    const tabla = await screen.findByRole('table', { name: 'Cargando toros candidatos' });
    expect(tabla).toHaveAttribute('aria-busy', 'true');
    expect(screen.getByRole('button', { name: /^Apto/ })).toBeDisabled();
    expect(await screen.findByRole('status')).toHaveTextContent('Calculando consanguinidad para 322 · Bonita');
    expect(screen.queryByRole('table', { name: 'Toros candidatos' })).not.toBeInTheDocument();
  });

  it('el filtro por veredicto deja solo esas filas', async () => {
    renderPagina('/apareamientos?hembraId=11');
    const tabla = await screen.findByRole('table', { name: 'Toros candidatos' });

    fireEvent.click(screen.getByRole('button', { name: /^Apto/ }));
    expect(within(tabla).getAllByRole('row').slice(1).map(f => within(f).getByRole('button').textContent))
      .toEqual(['Quijote (29HO15030)', '717 · Bravo']);
    expect(screen.getByRole('button', { name: /^Apto/ })).toHaveAttribute('aria-pressed', 'true');
  });

  it('si falla el ranking, "Reintentar" lo vuelve a pedir', async () => {
    mockRanking.mockRejectedValueOnce(new Error('caída'));
    renderPagina('/apareamientos?hembraId=11');

    fireEvent.click(await screen.findByRole('button', { name: 'Reintentar' }));
    await screen.findByRole('table', { name: 'Toros candidatos' });
    expect(mockRanking).toHaveBeenCalledTimes(2);
  });

  it('sin toros candidatos, el estado vacío manda a "Toros externos"', async () => {
    mockRanking.mockResolvedValue([]);
    renderPagina('/apareamientos?hembraId=11');

    expect(await screen.findByText(/No hay toros candidatos/)).toBeInTheDocument();
    vi.mocked(getExternos).mockResolvedValue([]);
    fireEvent.click(screen.getByRole('button', { name: 'Ir a toros externos' }));
    expect(await screen.findByText(/No hay toros externos cargados/)).toBeInTheDocument();
  });

  it('un cambio en "Toros externos" vuelve a calcular el ranking', async () => {
    vi.mocked(getExternos).mockResolvedValue([{
      id: 3, nombre: 'Faro', codigoNaab: '7HO11010', registro: null, sexo: 'MACHO', raza: null,
      fechaNacimiento: null, disponibleServicio: true, madre: null, padre: null,
    }]);
    vi.mocked(editarExterno).mockImplementation(async (_id, data) => ({
      id: 3, ...data, madre: null, padre: null,
    }));
    renderPagina('/apareamientos?hembraId=11&tab=toros');

    fireEvent.click(await screen.findByRole('checkbox', { name: 'Disponible para servicio: Faro' }));
    await vi.waitFor(() => expect(editarExterno).toHaveBeenCalled());
    fireEvent.click(screen.getByRole('tab', { name: 'Ranking' }));

    await screen.findByRole('table', { name: 'Toros candidatos' });
    await vi.waitFor(() => expect(mockRanking).toHaveBeenCalledTimes(2));
  });
});
