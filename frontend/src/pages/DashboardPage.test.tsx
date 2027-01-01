import { beforeEach, describe, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, useLocation } from 'react-router-dom';
import DashboardPage from './DashboardPage';
import { queryClient } from '../api/queryClient';
import { getCentroMando, getResumenEjecutivo, getSaludReproduccion, type CentroMandoResponse, type SaludReproduccionResponse } from '../api/dashboardApi';
import { getEstablecimientos } from '../api/establecimientosApi';
import { getRodeoLotes } from '../api/rodeoLotesApi';
import { useAuthStore } from '../store/authStore';
import { useEstablecimientoStore } from '../store/establecimientoStore';
import { updateAlertaEstado } from '../api/alertaApi';
import { useAlertasStream } from '../hooks/useAlertasStream';
import DialogHost from '../components/DialogHost';

vi.mock('react-leaflet', () => ({ MapContainer: () => <div data-testid="mapa" />, TileLayer: () => null, Marker: () => null, useMap: vi.fn() }));
vi.mock('../hooks/useAlertasStream', () => ({ useAlertasStream: vi.fn() }));
vi.mock('../api/alertaApi', async (original) => ({
  ...(await original<typeof import('../api/alertaApi')>()), updateAlertaEstado: vi.fn(),
}));
vi.mock('../api/rodeoLotesApi', () => ({ getRodeoLotes: vi.fn() }));
vi.mock('../api/dashboardApi', () => ({ getCentroMando: vi.fn(), getSaludReproduccion: vi.fn(), getResumenEjecutivo: vi.fn() }));
vi.mock('../api/animalesApi', async (original) => ({
  ...(await original<typeof import('../api/animalesApi')>()), getAnimales: async () => [], getAnimalesMapa: async () => [], getPesosEstablecimiento: async () => [],
}));
vi.mock('../api/establecimientosApi', () => ({ getEstablecimientos: vi.fn() }));
vi.mock('../components/AlertDetailSidebar', () => ({
  default: ({ alerta, alias, siguiente }: { alerta: { id: number }; alias?: string; siguiente?: { texto: string; alPresionar: () => void } }) =>
    <div role="dialog">Alerta {alerta.id} de {alias}<button onClick={siguiente?.alPresionar}>{siguiente?.texto}</button></div>,
}));
vi.stubGlobal('ResizeObserver', class { observe() {} disconnect() {} });
const mockMando = vi.mocked(getCentroMando);

/** Hoy, con una alerta de salud de `alias`. */
const mando = (alias: string): CentroMandoResponse => ({
  alertasPendientes: { total: 4, celo: 1, anestro: 2, salud: 1, perimetro: 0, aislamiento: 0, abigeato: 0 },
  ventanasAbiertas: { total: 0, porVencer: 0, perdidasUltimos30Dias: 0 },
  bajoObservacion: { total: 0, enfermos: 0, ids: [] },
  cobertura: {
    total: 3, ok: 1, calibrando: 0, sinSenial: 2, bateriaBaja: 0, sinCaravana: 0, porcentaje: 33,
    idsCalibrando: [], idsSinSenial: [5, 8], idsBateriaBaja: [], idsSinCaravana: [],
  },
  cola: [{
    alerta: { id: 9, tipo: 'SALUD', animalId: 5, tsGeneracion: new Date().toISOString(), estado: 'PENDIENTE', severidad: 'ALTA', accionRecomendada: '' },
    animal: { id: 5, idCaravanaOficial: null, alias, rodeoLoteNombre: null },
    ventana: null,
  }],
  ventanas: [],
  porInseminar: [],
  embudo: { totalReproductivos: 0, distribucion: {}, diasAbiertosPromedio: 0, vacasAbiertas: 0, inseminadasSinDiagnostico: 0 },
  tendencia: { semanas: [], tipos: [], datos: { CELO: [], SALUD: [], FUERA_DE_PERIMETRO: [] } },
  umbrales: {
    horasSinSenial: 24, bateriaBajaPorcentaje: 20, horasVentanaPorVencer: 6, diasDiagnosticoInseminada: 30, colaMax: 8,
    horasSaludSinAtender: 24, diasVaciaLarga: 120, diasGestacion: 283,
  },
});

/** Salud con una alerta de Lucero, Manchada enferma y dos partos de la semana del 07/01. */
const salud = (): SaludReproduccionResponse => {
  const { cola: [{ alerta, animal }], umbrales } = mando('Lucero');
  const manchada = { id: 6, idCaravanaOficial: null, alias: 'Manchada', rodeoLoteNombre: 'Secas' };
  return {
    periodoDias: 30,
    indicadores: { diasAbiertosPromedio: 0, vacasAbiertas: 0, idsVacasAbiertas: [], saludSinAtender: 0, celosSinAtender: 0, celosPorVencer: 0, animalesEnCalibracion: 0, idsEnCalibracion: [] },
    ventanas: [],
    embudo: {
      totalReproductivos: 2, distribucion: { GESTANTE: 2 }, vaciasLargas: [], anestroSinIntervencion: [], completitudPorcentaje: 100,
      inseminadasSinDiagnostico: [],
    },
    alertasSaludSinAtender: [{ alerta, animal }],
    enObservacion: [{ animal: manchada, estadoSalud: 'ENFERMO', ultimaIntervencionTipo: null, diasSinIntervencion: null }],
    partos: {
      semanas: [{ desde: '2026-12-31', animales: [] }, { desde: '2027-01-07', animales: [animal!, manchada] }],
      porDia: [], gestantesSinFecha: 0, vencidos: [manchada], totalGestantes: 2,
    },
    desempenyo: { reproductivos: 2, celosDetectados: 0, celosAtendidos: 0, celosDescartados: 0, ventanasPerdidas: 0, idsVentanasPerdidas: [], inseminadas: 3, gestantes: 1, inseminadasSinDiagnostico: 2 },
    reincidencia: { animales: [], lotes: [{ id: 70, nombre: 'Secas', salidas: 3 }] },
    ultimaIntervencion: { masReciente: null, sinIntervencionHaceMas: [] },
    umbrales,
  };
};

const Url = () => <output data-testid="url">{useLocation().search}</output>;
const abrir = (url: string) => render(
  <QueryClientProvider client={queryClient}>
    <MemoryRouter initialEntries={[url]}><DashboardPage /><DialogHost /><Url /></MemoryRouter>
  </QueryClientProvider>,
);

describe('DashboardPage', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    queryClient.clear();
    useAuthStore.setState({ rol: 'PRODUCTOR' });
    useEstablecimientoStore.setState({
      selectedId: 7,
      establecimientos: [{ id: 7, nombre: 'Tres Arroyos', activo: true }, { id: 8, nombre: 'La Aurora', activo: true }],
    });
    vi.mocked(getRodeoLotes).mockImplementation(async (id) =>
      [{ id: id * 10, nombre: `Lote de ${id}`, activo: true }] as Awaited<ReturnType<typeof getRodeoLotes>>);
    mockMando.mockImplementation(async (id) => mando(id === 7 ? 'Lucero' : 'Aurora'));
  });

  it('al cambiar de establecimiento descarta el lote elegido y los datos del anterior', async () => {
    abrir('/dashboard?lote=70');
    await screen.findByRole('link', { name: 'Lucero' });
    expect(mockMando).toHaveBeenCalledWith(7, 70);

    act(() => useEstablecimientoStore.setState({ selectedId: 8 }));

    expect(screen.queryByText('Lucero')).not.toBeInTheDocument();
    await screen.findByRole('link', { name: 'Aurora' });
    await waitFor(() => expect(screen.getByTestId('url')).toHaveTextContent(/^$/));
    expect(mockMando).not.toHaveBeenCalledWith(8, 70);
  });

  it('si falla la actualización conserva los datos, avisa y deja reintentar', async () => {
    abrir('/dashboard');
    await screen.findByRole('link', { name: 'Lucero' });
    mockMando.mockRejectedValueOnce(new Error('sin red'));

    fireEvent.click(screen.getByRole('button', { name: 'Refrescar' }));

    await screen.findByText(/No se pudo actualizar\. Estás viendo los datos de las/);
    expect(screen.getByRole('link', { name: 'Lucero' })).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Reintentar' }));
    await waitFor(() => expect(screen.queryByText(/No se pudo actualizar/)).not.toBeInTheDocument());
  });

  it('si los lotes no cargan, el filtro queda deshabilitado y se puede reintentar', async () => {
    vi.mocked(getRodeoLotes).mockRejectedValueOnce(new Error('sin red'));
    abrir('/dashboard');
    const reintentar = await screen.findByRole('button', { name: 'Reintentar cargar los lotes' });
    expect(screen.getByRole('combobox', { name: 'Lote' })).toBeDisabled();

    fireEvent.click(reintentar);

    await waitFor(() => expect(screen.getByRole('combobox', { name: 'Lote' })).toBeEnabled());
  });

  it('si la pestaña no carga no muestra el error técnico y lleva a Alertas', async () => {
    mockMando.mockRejectedValue({ response: { status: 500, data: { message: 'Error interno del servidor' } } });
    abrir('/dashboard');

    const aviso = await screen.findByRole('alert');
    expect(aviso).toHaveTextContent('No pudimos traer los datos. Probá de nuevo.');
    expect(aviso).not.toHaveTextContent('Error interno');
    expect(screen.getByRole('link', { name: 'Alertas' })).toHaveAttribute('href', '/alertas');
  });

  it('Refrescar conserva el foco e ignora las presiones de más', async () => {
    abrir('/dashboard');
    await screen.findByRole('link', { name: 'Lucero' });
    await waitFor(() => expect(screen.getByRole('button', { name: 'Refrescar' })).toHaveAttribute('aria-busy', 'false'));
    mockMando.mockReturnValue(new Promise(() => {}));
    const refrescar = screen.getByRole('button', { name: 'Refrescar' });
    refrescar.focus();

    fireEvent.click(refrescar);
    await waitFor(() => expect(refrescar).toHaveAttribute('aria-busy', 'true'));
    fireEvent.click(refrescar);

    expect(refrescar).toHaveFocus();
    expect(mockMando).toHaveBeenCalledTimes(2);
  });

  it('Atender abre el detalle de la alerta y el nombre lleva a la ficha', async () => {
    abrir('/dashboard');
    fireEvent.click(await screen.findByRole('button', { name: /^Atender: Lucero/ }));

    expect(screen.getByRole('dialog')).toHaveTextContent('Alerta 9 de Lucero');
    expect(screen.getByRole('link', { name: 'Lucero' })).toHaveAttribute('href', '/animales/5');
  });

  it('la cola dice cuántas alertas faltan y ofrece la siguiente', async () => {
    const m = mando('Lucero');
    const fila = (id: number, alias: string, tipo = 'SALUD') => ({
      ...m.cola[0], alerta: { ...m.cola[0].alerta, id, tipo }, animal: { ...m.cola[0].animal!, id, alias },
    });
    mockMando.mockResolvedValue({ ...m, cola: [fila(9, 'Lucero', 'CELO'), fila(10, 'Pampa'), fila(11, 'Negrita', 'CELO')] });
    useAuthStore.setState({ rol: 'CAMPERO' });
    abrir('/dashboard');

    fireEvent.click(await screen.findByRole('button', { name: /^Atender: Lucero/ }));
    expect(screen.getByText('Mostrando 3 de 4 alertas pendientes')).toBeInTheDocument();
    // El campero no procesa las de salud: saltea a Pampa.
    fireEvent.click(screen.getByRole('button', { name: 'Siguiente: Negrita' }));
    expect(screen.getByRole('dialog')).toHaveTextContent('Alerta 11 de Negrita');
    expect(screen.getByRole('button', { name: 'Siguiente: Lucero' })).toBeInTheDocument();
  });

  it('un aislamiento de varios animales nombra al primero y cuenta el resto', async () => {
    const m = mando('Estrella');
    mockMando.mockResolvedValue({ ...m, cola: [{
      ...m.cola[0], alerta: { ...m.cola[0].alerta, tipo: 'AISLAMIENTO_SOCIAL', animalesAislados: [{}, {}, {}] as never },
    }] });
    abrir('/dashboard');

    expect(await screen.findByRole('button', { name: 'Atender: Estrella y 2 más, aislamiento' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Estrella' })).toHaveAttribute('href', '/animales/5');
  });

  it('con varios problemas, las caravanas para revisar se resumen en un número sin contar las que calibran', async () => {
    const m = mando('Lucero');
    mockMando.mockResolvedValue({ ...m, cobertura: { ...m.cobertura, total: 8, sinCaravana: 1, idsSinCaravana: [6], calibrando: 4, idsCalibrando: [1, 2, 3, 4] } });
    abrir('/dashboard');

    const resumen = await screen.findByText('3 para revisar');
    expect(resumen.closest('details')).not.toHaveAttribute('open');
    expect(resumen.closest('details')!.querySelectorAll('a')).toHaveLength(3);
  });

  it('los indicadores abren la lista de sus animales y el anestro se cuenta aparte', async () => {
    abrir('/dashboard');

    expect(await screen.findByText('1 celo · 1 salud · 2 anestro')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '2 sin señal hace más de 24 h' })).toHaveAttribute('href', expect.stringContaining('ids=5%2C8'));
    expect(screen.queryByText(/próximamente/)).not.toBeInTheDocument();
  });

  it('con un lote elegido, las alertas pendientes abren Alertas con ese lote', async () => {
    abrir('/dashboard?lote=70');

    expect(await screen.findByTitle('Ver alertas pendientes')).toHaveAttribute('href', '/alertas?lote=70');
  });

  it('sin posiciones ni coordenadas del establecimiento no dibuja un mapa', async () => {
    abrir('/dashboard');
    expect(await screen.findByText('Sin posiciones recibidas')).toBeInTheDocument();
    expect(screen.queryByTestId('mapa')).not.toBeInTheDocument();

    act(() => useEstablecimientoStore.setState({ establecimientos: [{ id: 7, nombre: 'Tres Arroyos', activo: true, latitud: -38, longitud: -60 }] }));
    expect(screen.getByTestId('mapa')).toBeInTheDocument();
  });

  it('si falla la lista de establecimientos avisa y deja reintentar', async () => {
    useEstablecimientoStore.setState({ selectedId: null, establecimientos: [] });
    vi.mocked(getEstablecimientos).mockRejectedValueOnce(new Error('sin red')).mockResolvedValue(
      [{ id: 7, nombre: 'Tres Arroyos', activo: true }] as Awaited<ReturnType<typeof getEstablecimientos>>);
    await useEstablecimientoStore.getState().cargarEstablecimientos();
    abrir('/dashboard');

    expect(screen.getByText('No se pudieron cargar los establecimientos.')).toBeInTheDocument();
    expect(screen.queryByText(/Seleccioná un establecimiento/)).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Reintentar' }));
    expect(await screen.findByRole('link', { name: 'Lucero' })).toBeInTheDocument();
  });

  it('separa las ventanas por abrir de las abiertas', async () => {
    const m = mando('Lucero');
    const ventana = (alias: string, id: number, estado: 'ACTIVA' | 'FUTURA') => ({
      alerta: { ...m.cola[0].alerta, id, tipo: 'CELO', animalId: id }, animal: { ...m.cola[0].animal!, id, alias },
      ventana: { tiempoRestanteSegundos: 36000, porcentajeTranscurrido: 0, proximaAVencer: false, horasPorVencer: 6, estado },
    });
    mockMando.mockResolvedValue({
      ...m, ventanas: [ventana('Futura', 21, 'FUTURA'), ventana('Abierta', 22, 'ACTIVA')],
    });
    abrir('/dashboard');

    // Cerrada muestra solo la que cierra antes, aunque la otra abra antes de eso.
    expect(await screen.findByRole('heading', { name: 'Próxima en cerrar' })).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Futura' })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Ver las 2 ventanas' }));

    const grupo = screen.getByText('Por abrir');
    const despues = Node.DOCUMENT_POSITION_FOLLOWING;
    expect(grupo.compareDocumentPosition(screen.getByRole('link', { name: 'Futura' }))).toBe(despues);
    expect(screen.getByRole('link', { name: 'Abierta' }).compareDocumentPosition(grupo)).toBe(despues);
  });

  it('si la cola no trae la próxima ventana, la card ofrece el botón y abre el formulario', async () => {
    const m = mando('Lucero');
    mockMando.mockResolvedValue({ ...m, porInseminar: [{
      alerta: { ...m.cola[0].alerta, id: 31, tipo: 'CELO', estado: 'CONFIRMADA', animalId: 31 }, animal: { ...m.cola[0].animal!, id: 31, alias: 'Pampa' },
      ventana: { tiempoRestanteSegundos: 36000, porcentajeTranscurrido: 40, proximaAVencer: false, horasPorVencer: 6, estado: 'ACTIVA' },
    }] });
    abrir('/dashboard');

    fireEvent.click(await screen.findByRole('button', { name: 'Cargar inseminación: Pampa' }));
    expect(screen.queryByText('Sin ventanas activas')).not.toBeInTheDocument();
    expect(screen.getByRole('dialog', { name: 'Registrar inseminación' })).toHaveTextContent('Pampa');
  });

  it('en la cola, un celo confirmado pide la inseminación y no cuenta como pendiente ni se elige', async () => {
    const m = mando('Lucero');
    mockMando.mockResolvedValue({ ...m, cola: [{
      alerta: { ...m.cola[0].alerta, id: 31, tipo: 'CELO', estado: 'CONFIRMADA', animalId: 31 }, animal: { ...m.cola[0].animal!, id: 31, alias: 'Pampa' },
      ventana: { tiempoRestanteSegundos: 36000, porcentajeTranscurrido: 40, proximaAVencer: false, horasPorVencer: 6, estado: 'ACTIVA' },
    }, ...m.cola, { ...m.cola[0], alerta: { ...m.cola[0].alerta, id: 10 } }] });
    abrir('/dashboard');

    expect(await screen.findByText('Mostrando 2 de 4 alertas pendientes')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Elegir varias' }));
    expect(screen.getByRole('checkbox', { name: 'Elegir: Pampa, celo' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Cancelar' })).toHaveFocus();
    fireEvent.click(screen.getByRole('button', { name: 'Cancelar' }));
    expect(screen.getByRole('button', { name: 'Elegir varias' })).toHaveFocus();

    fireEvent.click(screen.getByRole('button', { name: 'Cargar inseminación: Pampa' }));
    expect(screen.getByRole('dialog', { name: 'Registrar inseminación' })).toHaveTextContent('Pampa');
  });

  it('si otra persona ya procesó una de las elegidas, lo dice y no la deja elegida', async () => {
    const m = mando('Lucero');
    mockMando.mockResolvedValue({ ...m, cola: [m.cola[0], { ...m.cola[0], alerta: { ...m.cola[0].alerta, id: 10 }, animal: { ...m.cola[0].animal!, id: 10, alias: 'Pampa' } }] });
    vi.mocked(updateAlertaEstado).mockImplementation(async (id) => { if (id === 10) throw { response: { status: 409 } }; return undefined as never; });
    abrir('/dashboard');

    fireEvent.click(await screen.findByRole('button', { name: 'Elegir varias' }));
    fireEvent.click(screen.getByRole('checkbox', { name: 'Elegir: Lucero, salud' }));
    fireEvent.click(screen.getByRole('checkbox', { name: 'Elegir: Pampa, salud' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirmar' }));
    await screen.findByText('Lucero, Pampa. No se puede deshacer.');
    fireEvent.click(screen.getByRole('dialog').querySelector('.modal-footer .btn:last-child')!);

    expect(await screen.findByText('Se guardaron 1 de 2. A una ya la había procesado otra persona.')).toBeInTheDocument();
    expect(screen.queryByLabelText('Elegir: Pampa, salud')).not.toBeInTheDocument();
    fireEvent.click(screen.getByText('Aceptar'));
  });

  it('mientras carga otro lote, las ventanas abiertas no figuran vencidas', async () => {
    const m = mando('Lucero');
    mockMando.mockResolvedValueOnce({ ...m, ventanas: [{
      alerta: { ...m.cola[0].alerta, id: 22, tipo: 'CELO' }, animal: m.cola[0].animal,
      ventana: { tiempoRestanteSegundos: 36000, porcentajeTranscurrido: 0, proximaAVencer: false, horasPorVencer: 6, estado: 'ACTIVA' },
    }] }).mockReturnValue(new Promise(() => {}));
    abrir('/dashboard');
    await screen.findByText(/10 h restantes|9 h 59 min/);

    fireEvent.change(await screen.findByRole('combobox', { name: /lote/i }), { target: { value: '70' } });

    await waitFor(() => expect(mockMando).toHaveBeenCalledWith(7, 70));
    expect(screen.getByText(/10 h restantes|9 h 59 min/)).toBeInTheDocument();
    expect(screen.queryByText(/vencida/i)).not.toBeInTheDocument();
  });

  it('en Por lote la tabla se ordena y la tendencia escribe sus valores', async () => {
    const lote = { animales: 1, coberturaPorcentaje: 90, alertasPendientes: 0, ventanasPerdidas: 0, vaciasLargasPorcentaje: 0 };
    vi.mocked(getResumenEjecutivo).mockResolvedValue({
      periodoDias: 30,
      rodeos: [{ ...lote, id: 1, nombre: 'Secas', alertasCada100: 50 }, { ...lote, id: 2, nombre: 'Vaquillonas', alertasCada100: 9 }],
      promedio: { coberturaPorcentaje: 90, alertasCada100: 30, ventanasPerdidas: 0, vaciasLargasPorcentaje: 0 },
      equipo: { enCola: 0, porcentajeAtendidas: 0, porcentajeDescartadas: 0, totalGeneradas: 0, totalAtendidas: 0, tiempoAtencion: [] },
      tendencia: { semanas: ['2026-W52', '2026-W53'], tipos: ['CELO'], datos: { CELO: [4, 7], SALUD: [], FUERA_DE_PERIMETRO: [] } },
      umbrales: mando('').umbrales,
    });
    abrir('/dashboard?tab=ejecutivo');
    const primero = () => screen.getAllByRole('row')[1];

    expect(await screen.findByText('Secas')).toBeInTheDocument();
    expect(screen.getByRole('row', { name: 'Celo 4 7' })).toBeInTheDocument();
    // Sin alertas en el período no hay porcentaje de atendidas.
    expect(screen.getByText('Atendidas').parentElement).toHaveTextContent('—');
    expect(document.title).toBe('Por lote y equipo | VigIA');
    expect(primero()).toHaveTextContent('Secas');
    fireEvent.click(screen.getByRole('button', { name: /Alertas cada 100 animales/ }));
    expect(primero()).toHaveTextContent('Vaquillonas');
  });

  it('en Salud las filas y las barras de partos son botones o enlaces, y el estado está escrito', async () => {
    vi.mocked(getSaludReproduccion).mockResolvedValue(salud());
    abrir('/dashboard?tab=salud');

    expect(await screen.findByRole('link', { name: /Enfermo.*Manchada/ })).toHaveAttribute('href', '/animales/6');
    expect(screen.getByRole('button', { name: 'Salud y reproducción' })).toHaveAttribute('aria-current', 'page');

    fireEvent.click(screen.getByRole('button', { name: /ALTA.*Lucero/ }));
    expect(screen.getByRole('dialog')).toHaveTextContent('Alerta 9');

    expect(screen.getByText('2 inseminadas sin diagnóstico')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Semana del 07/01: 2 partos esperados' }));
    expect(screen.getByTestId('url')).toHaveTextContent('ids=5%2C6');
  });

  it('varias alertas del mismo tipo se resuelven juntas; las que fallan quedan elegidas', async () => {
    const m = mando('Lucero');
    const fila = (id: number, alias: string, tipo = 'SALUD') => ({
      ...m.cola[0], alerta: { ...m.cola[0].alerta, id, tipo }, animal: { ...m.cola[0].animal!, id, alias },
    });
    mockMando.mockResolvedValue({ ...m, cola: [fila(9, 'Lucero'), fila(10, 'Pampa'), fila(11, 'Negrita', 'FUERA_DE_PERIMETRO')] });
    vi.mocked(updateAlertaEstado).mockImplementation(async (id) => { if (id === 10) throw new Error('sin red'); return undefined as never; });
    abrir('/dashboard');

    fireEvent.click(await screen.findByRole('button', { name: 'Elegir varias' }));
    fireEvent.click(screen.getByRole('checkbox', { name: 'Elegir: Lucero, salud' }));
    expect(screen.getByRole('checkbox', { name: 'Elegir: Negrita, perímetro' })).toBeDisabled();
    fireEvent.click(screen.getByRole('checkbox', { name: 'Elegir: Pampa, salud' }));
    fireEvent.click(screen.getByRole('button', { name: 'Descartar' }));

    expect(await screen.findByText('Lucero, Pampa. No se puede deshacer.')).toBeInTheDocument();
    expect(updateAlertaEstado).not.toHaveBeenCalled();
    expect(screen.getByRole('dialog').querySelector('.btn-vigia-cancel')).toHaveFocus();
    fireEvent.click(screen.getByRole('dialog').querySelector('.btn-vigia-danger')!);

    expect(await screen.findByText(/Se guardaron 1 de 2/)).toBeInTheDocument();
    expect(updateAlertaEstado).toHaveBeenCalledWith(9, 'DESCARTADA');
    expect(screen.getByLabelText('Elegir: Lucero, salud')).not.toBeChecked();
    expect(screen.getByLabelText('Elegir: Pampa, salud')).toBeChecked();
    fireEvent.click(screen.getByText('Aceptar'));
  });

  it('la primera carga muestra el esqueleto al menos 250 ms; refrescar no espera', async () => {
    const inicio = performance.now();
    const { container } = abrir('/dashboard');
    expect(container.querySelector('.esqueleto-hueso')).toBeInTheDocument();
    await screen.findByRole('link', { name: 'Lucero' });
    expect(performance.now() - inicio).toBeGreaterThanOrEqual(245);
    // Se desvanece encima del contenido, sin tapárselo a nadie, y se va
    expect(container.querySelector('.esqueleto-saliendo')).toHaveAttribute('inert');
    await waitFor(() => expect(container.querySelector('.esqueleto-hueso')).not.toBeInTheDocument());

    mockMando.mockResolvedValue(mando('Aurora'));
    fireEvent.click(screen.getByRole('button', { name: 'Refrescar' }));
    await screen.findByRole('link', { name: 'Aurora' }, { timeout: 200 });
  });

  it('sin conexión en vivo lo dice junto a la hora', async () => {
    vi.mocked(useAlertasStream).mockReturnValue(true);
    abrir('/dashboard');
    expect(await screen.findByText(/Sin conexión en vivo.*Actualizado a las/)).toBeInTheDocument();
    vi.mocked(useAlertasStream).mockReturnValue(false);
  });

  it('muestra la próxima ventana y el resto a pedido; el indicador abre todas', async () => {
    const m = mando('Lucero');
    mockMando.mockResolvedValue({ ...m, ventanasAbiertas: { total: 7, porVencer: 0, perdidasUltimos30Dias: 0 }, ventanas: Array.from({ length: 7 }, (_, i) => ({
      alerta: { ...m.cola[0].alerta, id: 40 + i, tipo: 'CELO' }, animal: { ...m.cola[0].animal!, id: 40 + i, alias: `Vaca ${i}` },
      ventana: { tiempoRestanteSegundos: 36000, porcentajeTranscurrido: 0, proximaAVencer: false, horasPorVencer: 3, estado: 'ACTIVA' as const },
    })) });
    abrir('/dashboard');

    fireEvent.click(await screen.findByRole('button', { name: 'Ver las 7 ventanas' }));
    expect(screen.getAllByRole('button', { name: /^Atender celo/ })).toHaveLength(7);
    fireEvent.click(screen.getByRole('button', { name: 'Ver menos' }));
    expect(screen.getAllByRole('button', { name: /^Atender celo/ })).toHaveLength(1);

    Element.prototype.scrollIntoView = vi.fn();
    fireEvent.click(screen.getByTitle('Ver las ventanas de inseminación'));
    expect(screen.getAllByRole('button', { name: /^Atender celo/ })).toHaveLength(7);
  });

  it('sin animales, Por lote explica cómo empezar en vez de mostrar ceros', async () => {
    vi.mocked(getResumenEjecutivo).mockResolvedValue({
      periodoDias: 30, rodeos: [], promedio: { coberturaPorcentaje: 0, alertasCada100: 0, ventanasPerdidas: 0, vaciasLargasPorcentaje: 0 },
      equipo: { enCola: 0, porcentajeAtendidas: 0, porcentajeDescartadas: 0, totalGeneradas: 0, totalAtendidas: 0, tiempoAtencion: [] },
      tendencia: { semanas: [], tipos: [], datos: {} }, umbrales: mando('').umbrales,
    } as never);
    abrir('/dashboard?tab=ejecutivo');
    expect(await screen.findByText('Todavía no hay animales en este establecimiento')).toBeInTheDocument();
  });
});
