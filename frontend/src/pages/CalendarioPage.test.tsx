import { afterEach, beforeEach, describe, expect, it, onTestFinished, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import CalendarioPage from './CalendarioPage';
import DialogHost from '../components/DialogHost';
import { crearEvento, editarEvento, eliminarEvento, getEventos, type Evento } from '../api/eventosApi';
import { useEstablecimientoStore } from '../store/establecimientoStore';

vi.mock('../api/eventosApi', () => ({
  getEventos: vi.fn(), crearEvento: vi.fn(), editarEvento: vi.fn(), eliminarEvento: vi.fn(),
}));
// La parte de Google está en CalendarioGoogle.test.tsx.
vi.mock('../api/googleCalendarApi', () => ({
  getEstadoGoogle: async () => ({ estado: 'NO_DISPONIBLE', email: null, envioActivo: false, lecturaActiva: false }),
}));
const mockGet = vi.mocked(getEventos);

const evento = (id: number, fecha: string, titulo: string, resto: Partial<Evento> = {}): Evento => ({
  id, establecimientoId: 7, fecha, titulo, hora: '08:00', tipo: 'SANITARIO', lugar: null, descripcion: null, version: 3, puedeEditar: true, ...resto,
});

/** Lo que "tiene" la API, por establecimiento. */
let guardados: Record<number, Evento[]>;

const grilla = () => screen.getByRole('region', { name: /^Eventos de/ });
const proximos = () => screen.getByRole('region', { name: 'Próximos eventos' });
const boton = (name: string | RegExp) => screen.getByRole('button', { name });
const clic = (name: string | RegExp) => fireEvent.click(boton(name));
const escribir = (label: string, value: string) => fireEvent.change(screen.getByLabelText(label), { target: { value } });
const abrirPagina = async () => {
  render(<><CalendarioPage /><DialogHost /></>, { wrapper: MemoryRouter });
  await waitFor(() => expect(screen.queryByText(/^Cargando/)).not.toBeInTheDocument());
};
const abrirDetalle = async (titulo: RegExp) => {
  fireEvent.click(within(grilla()).getByRole('button', { name: titulo }));
  return screen.findByRole('dialog');
};

/**
 * Desde acá el tiempo lo mueve `pasar`: sirve para mirar en medio de una animación. No usar con `waitFor` ni `find`.
 * jsdom no carga el CSS de Bootstrap: sin esto las animaciones durarían 0.
 */
const frenarElTiempo = () => {
  vi.useFakeTimers({ now: new Date('2026-12-29T15:00:00Z'), toFake: ['Date', 'setTimeout', 'clearTimeout'] });
  const estilo = document.head.appendChild(document.createElement('style'));
  estilo.textContent = '.modal, .offcanvas { transition-duration: 0.3s; }';
  onTestFinished(() => estilo.remove());
};
const pasar = (ms: number) => act(async () => { await vi.advanceTimersByTimeAsync(ms); });
const YA_NO_ESTA = 'Otra persona eliminó este evento o le cambió la fecha.';

describe('CalendarioPage', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.useFakeTimers({ now: new Date('2026-12-29T15:00:00Z'), toFake: ['Date'] });
    useEstablecimientoStore.setState({
      selectedId: 7,
      establecimientos: [{ id: 7, nombre: 'Tres Arroyos', activo: true }, { id: 8, nombre: 'La Aurora', activo: true }],
    });
    guardados = {
      7: [
        evento(1, '2026-12-03', 'Control sanitario'),
        evento(2, '2026-12-29', 'Revisar aguadas', { tipo: 'MANEJO', hora: '17:00', lugar: 'Potrero 1', descripcion: 'Llevar boyas' }),
        evento(3, '2026-12-30', 'Inseminación', { tipo: 'REPRODUCTIVO' }),
        evento(4, '2027-01-02', 'Recorrida', { tipo: 'MANEJO' }),
        evento(5, '2027-01-05', 'Vacunación', { hora: null }),
        evento(6, '2027-02-10', 'Tacto', { tipo: 'REPRODUCTIVO' }),
      ],
      8: [evento(20, '2026-12-15', 'De La Aurora', { establecimientoId: 8 })],
    };
    mockGet.mockImplementation(async (id, desde, hasta) =>
      guardados[id].filter(e => e.fecha >= desde && e.fecha <= hasta));
  });
  afterEach(() => { vi.useRealTimers(); vi.unstubAllEnvs(); });

  it('muestra las semanas del mes y los próximos 4 desde hoy, aunque se mire otro mes', async () => {
    await abrirPagina();

    expect(screen.getByRole('heading', { name: 'Diciembre 2026' })).toBeInTheDocument();
    expect(within(grilla()).getAllByRole('button', { name: /^Crear evento/ })).toHaveLength(35);
    expect(within(grilla()).getByRole('button', { name: /Recorrida, 2 de enero/ })).toBeInTheDocument();
    const cuatro = ['Revisar aguadas', 'Inseminación', 'Recorrida', 'Vacunación'];
    const titulos = () => within(proximos()).getAllByRole('button').map(b => b.querySelector('strong')?.textContent);
    expect(titulos()).toEqual(cuatro);
    expect(within(proximos()).getByText('Mar 5/1 · Todo el día')).toBeInTheDocument();

    clic('Mes siguiente');
    expect(screen.getByRole('heading', { name: 'Enero 2027' })).toBeInTheDocument();
    // El de todo el día va sin hora en la grilla.
    expect((await within(grilla()).findByRole('button', { name: /Vacunación/ })).textContent).toBe('Vacunación, 5 de enero');
    expect(within(grilla()).queryByRole('button', { name: /Control sanitario/ })).not.toBeInTheDocument();
    expect(titulos()).toEqual(cuatro);

    clic('Mes anterior');
    expect(await within(grilla()).findByRole('button', { name: /Control sanitario/ })).toBeInTheDocument();
    clic('Mes anterior');
    clic('Mes siguiente');
    expect(screen.getByRole('heading', { name: 'Diciembre 2026' })).toBeInTheDocument();
  });

  it('hoy es la fecha de Argentina: a las 23:59 del 31 un navegador en UTC sigue en diciembre', async () => {
    vi.stubEnv('TZ', 'UTC');
    vi.setSystemTime(new Date('2027-01-01T02:59:00Z'));
    expect(new Date().getDate()).toBe(1);
    await abrirPagina();

    expect(screen.getByRole('heading', { name: 'Diciembre 2026' })).toBeInTheDocument();
    expect(boton('Crear evento el 31 de diciembre')).toHaveAttribute('aria-current', 'date');
    expect(boton('Crear evento el 1 de enero')).not.toHaveAttribute('aria-current');
  });

  it('un filtro esconde y vuelve a mostrar su tipo, en la grilla y en los próximos', async () => {
    await abrirPagina();

    clic('Manejo');
    expect(boton('Manejo')).toHaveAttribute('aria-pressed', 'false');
    expect(screen.queryByRole('button', { name: /Revisar aguadas/ })).not.toBeInTheDocument();
    // Los próximos se completan con el que sigue.
    expect(within(proximos()).getByRole('button', { name: /Tacto/ })).toBeInTheDocument();
    expect(within(grilla()).getByRole('button', { name: /Control sanitario/ })).toBeInTheDocument();

    clic('Manejo');
    expect(screen.getAllByRole('button', { name: /Revisar aguadas/ })).toHaveLength(2);
  });

  it('sin título, fecha o tipo avisa y no guarda', async () => {
    await abrirPagina();
    clic('Nuevo evento');
    await screen.findByRole('dialog');
    expect(screen.getByLabelText('Hora')).toHaveValue('08:00');

    escribir('Título', '   ');
    escribir('Tipo', 'MANEJO');
    clic('Crear y compartir');

    expect(screen.getByRole('alert')).toHaveTextContent(/^Completá el título, la fecha y el tipo\.$/);
    expect(crearEvento).not.toHaveBeenCalled();
  });

  it('al crear salta al mes del evento, prende su filtro y avisa', async () => {
    vi.mocked(crearEvento).mockImplementation(async (id, datos) => {
      const nuevo = evento(50, datos.fecha, datos.titulo, { ...datos, establecimientoId: id });
      guardados[id].push(nuevo);
      return nuevo;
    });
    await abrirPagina();
    clic('Sanitario');
    clic('Crear evento el 10 de diciembre');
    await screen.findByRole('dialog');
    expect(screen.getByLabelText('Fecha')).toHaveValue('2026-12-10');

    escribir('Título', ' Vacunación del rodeo ');
    escribir('Fecha', '2027-03-08');
    fireEvent.click(screen.getByLabelText('Todo el día'));
    expect(screen.getByLabelText('Hora')).toBeDisabled();
    escribir('Tipo', 'SANITARIO');
    escribir('Descripción (opcional)', ' Traer:\n- vacunas ');
    clic('Crear y compartir');

    expect(await screen.findByText('Evento compartido con el establecimiento.')).toBeInTheDocument();
    expect(crearEvento).toHaveBeenCalledWith(7,
      { titulo: 'Vacunación del rodeo', fecha: '2027-03-08', hora: null, tipo: 'SANITARIO', lugar: null, descripcion: 'Traer:\n- vacunas' });
    expect(screen.getByRole('heading', { name: 'Marzo 2027' })).toBeInTheDocument();
    expect(boton('Sanitario')).toHaveAttribute('aria-pressed', 'true');
    expect(await within(grilla()).findByRole('button', { name: /Vacunación del rodeo/ })).toBeInTheDocument();
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
  });

  it('si falla el alta, lo dice y no pierde lo escrito', async () => {
    vi.mocked(crearEvento).mockRejectedValue({ response: { status: 500 } });
    await abrirPagina();
    clic('Nuevo evento');
    await screen.findByRole('dialog');
    escribir('Título', 'Vacunación');
    escribir('Tipo', 'SANITARIO');
    clic('Crear y compartir');

    expect(await screen.findByRole('alert')).toHaveTextContent('No se pudo guardar el evento.');
    expect(screen.getByLabelText('Título')).toHaveValue('Vacunación');
    expect(boton('Crear y compartir')).toBeEnabled();
  });

  it('sin permiso para editar, el detalle no ofrece editar ni eliminar', async () => {
    guardados[7][0].puedeEditar = false;
    await abrirPagina();

    const detalle = await abrirDetalle(/Control sanitario/);
    expect(within(detalle).getByText('Sanitario')).toBeInTheDocument();
    expect(within(detalle).getAllByRole('button').map(b => b.getAttribute('aria-label'))).toEqual(['Cerrar']);
  });

  it('editar abre el formulario con los datos y manda la versión; un 409 muestra el mensaje y recarga', async () => {
    vi.mocked(editarEvento).mockRejectedValue({ response: { status: 409, data: { message: 'Otra persona lo modificó.' } } });
    await abrirPagina();

    const detalle = await abrirDetalle(/Revisar aguadas/);
    expect(within(detalle).getByText('Llevar boyas')).toBeInTheDocument();
    fireEvent.click(within(detalle).getByRole('button', { name: 'Editar' }));
    expect(await screen.findByLabelText('Título')).toHaveValue('Revisar aguadas');
    expect(screen.getByLabelText('Hora')).toHaveValue('17:00');
    expect(screen.getByLabelText('Lugar (opcional)')).toHaveValue('Potrero 1');
    expect(screen.getByLabelText('Descripción (opcional)')).toHaveValue('Llevar boyas');
    guardados[7][1] = evento(2, '2026-12-29', 'Cambiado por otro', { tipo: 'MANEJO', version: 4 });
    escribir('Título', 'Mi cambio');
    clic('Guardar cambios');

    expect(await screen.findByText('Otra persona lo modificó.')).toBeInTheDocument();
    expect(editarEvento).toHaveBeenCalledWith(2,
      { titulo: 'Mi cambio', fecha: '2026-12-29', hora: '17:00', tipo: 'MANEJO', lugar: 'Potrero 1', descripcion: 'Llevar boyas', version: 3 });
    clic('Aceptar');
    await waitFor(() => expect(screen.queryByLabelText('Título')).not.toBeInTheDocument());
    expect(within(grilla()).getByRole('button', { name: /Cambiado por otro/ })).toBeInTheDocument();
  });

  it('eliminar pide confirmación: cancelar no borra, confirmar sí', async () => {
    vi.mocked(eliminarEvento).mockImplementation(async id => { guardados[7] = guardados[7].filter(e => e.id !== id); });
    await abrirPagina();

    const detalle = await abrirDetalle(/Control sanitario/);
    fireEvent.click(within(detalle).getByRole('button', { name: 'Eliminar' }));
    clic('Cancelar');
    expect(eliminarEvento).not.toHaveBeenCalled();

    fireEvent.click(within(detalle).getByRole('button', { name: 'Eliminar' }));
    fireEvent.click(screen.getAllByRole('button', { name: 'Eliminar' }).at(-1)!);
    expect(await screen.findByText('Evento eliminado.')).toBeInTheDocument();
    expect(eliminarEvento).toHaveBeenCalledWith(1);
    await waitFor(() =>
      expect(within(grilla()).queryByRole('button', { name: /Control sanitario/ })).not.toBeInTheDocument());
  });

  it('con el detalle abierto, si otro lo cambia muestra y edita lo nuevo', async () => {
    vi.mocked(editarEvento).mockImplementation(async (id, datos) => evento(id, datos.fecha, datos.titulo, datos));
    await abrirPagina();
    const detalle = await abrirDetalle(/Revisar aguadas/);
    guardados[7][1] = evento(2, '2026-12-30', 'Cambiado por otro', { tipo: 'MANEJO', version: 4 });
    fireEvent.focus(window);

    expect(await within(detalle).findByRole('heading', { name: 'Cambiado por otro' })).toBeInTheDocument();
    fireEvent.click(within(detalle).getByRole('button', { name: 'Editar' }));
    expect(await screen.findByLabelText('Título')).toHaveValue('Cambiado por otro');
    expect(screen.getByLabelText('Fecha')).toHaveValue('2026-12-30');
    escribir('Lugar (opcional)', 'Manga');
    clic('Guardar cambios');
    expect(await screen.findByText('Cambios guardados.')).toBeInTheDocument();
    expect(editarEvento).toHaveBeenCalledWith(2, expect.objectContaining({ lugar: 'Manga', version: 4 }));
  });

  it('con el detalle abierto, si otro lo elimina lo dice y no deja editarlo', async () => {
    await abrirPagina();
    const detalle = await abrirDetalle(/Revisar aguadas/);
    guardados[7].splice(1, 1);
    fireEvent.focus(window);

    expect(await within(detalle).findByText(YA_NO_ESTA)).toBeInTheDocument();
    expect(within(detalle).getAllByRole('button').map(b => b.getAttribute('aria-label'))).toEqual(['Cerrar']);
  });

  it('si lo eliminan justo al pasar del detalle al formulario, avisa y no lo abre', async () => {
    await abrirPagina();
    frenarElTiempo();
    fireEvent.click(within(grilla()).getByRole('button', { name: /Revisar aguadas/ }));
    await pasar(1000);
    guardados[7].splice(1, 1);
    fireEvent.focus(window);
    clic('Editar');
    await pasar(100); // la recarga
    await pasar(1000);

    expect(screen.getByText(YA_NO_ESTA)).toBeInTheDocument();
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });

  it('cada aviso dura lo suyo aunque diga lo mismo, y eliminar uno mismo no dice que fue otro', async () => {
    vi.mocked(eliminarEvento).mockImplementation(async id => { guardados[7] = guardados[7].filter(e => e.id !== id); });
    await abrirPagina();
    frenarElTiempo();
    const eliminar = async (titulo: RegExp) => {
      fireEvent.click(within(grilla()).getByRole('button', { name: titulo }));
      await pasar(1000);
      clic('Eliminar');
      fireEvent.click(screen.getAllByRole('button', { name: 'Eliminar' }).at(-1)!);
      await pasar(100);
      // La recarga ya llegó y el detalle todavía se está cerrando.
      expect(within(grilla()).queryByRole('button', { name: titulo })).not.toBeInTheDocument();
      expect(screen.getByRole('heading', { name: titulo })).toBeInTheDocument();
      expect(screen.queryByText(YA_NO_ESTA)).not.toBeInTheDocument();
    };
    await eliminar(/Control sanitario/);
    await pasar(4000);
    await eliminar(/Revisar aguadas/);
    await pasar(5000);
    expect(screen.getByText('Evento eliminado.')).toBeInTheDocument();
    await pasar(1000);
    expect(screen.queryByText('Evento eliminado.')).not.toBeInTheDocument();
  });

  it('al abrir el formulario el foco va al título, salvo que ya se haya pasado a otro campo', async () => {
    await abrirPagina();
    frenarElTiempo();
    clic('Nuevo evento');
    await pasar(1000);
    expect(screen.getByLabelText('Título')).toHaveFocus();
    clic('Cancelar');
    await pasar(1000);

    clic('Nuevo evento');
    await pasar(100);
    expect(screen.getByLabelText('Título')).not.toHaveFocus();
    act(() => screen.getByLabelText('Lugar (opcional)').focus());
    await pasar(1000);
    expect(screen.getByLabelText('Lugar (opcional)')).toHaveFocus();
  });

  it('dos clics seguidos en guardar mandan un solo pedido', async () => {
    let responder!: () => void;
    vi.mocked(crearEvento).mockImplementation((_id, datos) =>
      new Promise(ok => { responder = () => ok(evento(50, datos.fecha, datos.titulo)); }));
    await abrirPagina();
    clic('Nuevo evento');
    await screen.findByRole('dialog');
    escribir('Título', 'Vacunación del rodeo');
    escribir('Tipo', 'SANITARIO');
    clic('Crear y compartir');
    clic('Crear y compartir');
    expect(crearEvento).toHaveBeenCalledTimes(1);

    await act(async () => responder());
    expect(await screen.findByText('Evento compartido con el establecimiento.')).toBeInTheDocument();
    expect(crearEvento).toHaveBeenCalledTimes(1);
  });

  it('al cerrar el detalle o el formulario, el foco vuelve al botón que lo abrió', async () => {
    await abrirPagina();
    for (const [abre, cierra] of [
      [boton('Nuevo evento'), 'Cancelar'],
      [boton('Crear evento el 10 de diciembre'), 'Cerrar'],
      [within(grilla()).getByRole('button', { name: /Control sanitario/ }), 'Cerrar'],
      [within(proximos()).getByRole('button', { name: /Tacto|Vacunación/ }), 'Cerrar'],
    ] as const) {
      act(() => abre.focus());
      fireEvent.click(abre);
      const panel = await screen.findByRole('dialog');
      await waitFor(() => expect(panel).toContainElement(document.activeElement as HTMLElement));
      fireEvent.click(within(panel).getByRole('button', { name: cierra }));
      await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
      expect(abre).toHaveFocus();
    }
  });

  it('una respuesta tardía de otro establecimiento no se muestra', async () => {
    const tardias: (() => void)[] = [];
    const normal = mockGet.getMockImplementation()!;
    mockGet.mockImplementation((id, desde, hasta) => id === 8 ? normal(id, desde, hasta)
      : new Promise(resolve => tardias.push(() => resolve(guardados[7]))));
    render(<CalendarioPage />, { wrapper: MemoryRouter });

    act(() => useEstablecimientoStore.setState({ selectedId: 8 }));
    expect(await within(grilla()).findByRole('button', { name: /De La Aurora/ })).toBeInTheDocument();
    expect(tardias).toHaveLength(2);
    await act(async () => tardias.forEach(t => t()));

    expect(within(grilla()).getByRole('button', { name: /De La Aurora/ })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Control sanitario/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Revisar aguadas/ })).not.toBeInTheDocument();
  });

  it('al volver a la ventana trae lo que crearon otros', async () => {
    await abrirPagina();
    guardados[7].push(evento(60, '2026-12-20', 'De otro miembro'));

    fireEvent.focus(window);

    expect(await within(grilla()).findByRole('button', { name: /De otro miembro/ })).toBeInTheDocument();
  });

  it('si falla la carga ofrece reintentar', async () => {
    mockGet.mockRejectedValueOnce({ response: { data: { message: 'Sin conexión con la base.' } } });
    await abrirPagina();
    const aviso = screen.getByRole('alert');
    expect(aviso).toHaveTextContent('Sin conexión con la base.');

    fireEvent.click(within(aviso).getByRole('button', { name: 'Reintentar' }));

    expect(await within(grilla()).findByRole('button', { name: /Control sanitario/ })).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('sin eventos lo dice, y sin establecimiento pide elegir uno', async () => {
    guardados[7] = [];
    await abrirPagina();
    expect(screen.getByText('No hay eventos en este mes.')).toBeInTheDocument();
    expect(screen.getByText('No hay eventos próximos.')).toBeInTheDocument();

    act(() => useEstablecimientoStore.setState({ selectedId: null }));
    expect(screen.getByText(/Seleccioná un establecimiento en la barra de navegación/)).toBeInTheDocument();
  });
});
