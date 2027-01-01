import { StrictMode } from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes, useLocation, useNavigate } from 'react-router-dom';
import CalendarioPage from './CalendarioPage';
import GoogleCalendarCallbackPage from './GoogleCalendarCallbackPage';
import ProtectedRoute from '../components/ProtectedRoute';
import DialogHost from '../components/DialogHost';
import axiosClient from '../api/axiosClient';
import { getEventos, type Evento } from '../api/eventosApi';
import { irAGoogle, type EstadoGoogle, type EventoPersonal } from '../api/googleCalendarApi';
import { useAuthStore } from '../store/authStore';
import { useDialogStore } from '../store/dialogStore';
import { useEstablecimientoStore } from '../store/establecimientoStore';

vi.mock('../components/Sidebar', () => ({ default: () => null }));
vi.mock('../api/eventosApi', () => ({ getEventos: vi.fn() }));
vi.mock('../api/axiosClient', () => ({
  default: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), delete: vi.fn() },
}));
const api = vi.mocked(axiosClient);

const CONECTADO: EstadoGoogle = { estado: 'CONECTADO', email: 'ana@gmail.com', envioActivo: true, lecturaActiva: true };
const SIN_CONEXION: EstadoGoogle = { estado: 'DESCONECTADO', email: null, envioActivo: false, lecturaActiva: false };
const GOOGLE = 'https://accounts.google.com/o/oauth2/v2/auth?client_id=x';

/** Lo que "tiene" el servidor. */
let estado: EstadoGoogle;
let personales: EventoPersonal[];
const falla = (status: number, message?: string) => ({ response: { status, data: message ? { message } : '' } });
const irA = vi.fn();

const evento = (id: number, fecha: string, hora: string | null, titulo: string): Evento => ({
  id, establecimientoId: 7, fecha, hora, titulo, tipo: 'SANITARIO', lugar: null, descripcion: null, version: 0, puedeEditar: true,
});

const tarjeta = () => screen.getByRole('region', { name: 'Google Calendar' });
const grilla = () => screen.getByRole('region', { name: /^Eventos de/ });
const proximos = () => screen.getByRole('region', { name: 'Próximos eventos' });
const boton = (name: string | RegExp) => screen.getByRole('button', { name });
const clic = (name: string | RegExp) => fireEvent.click(boton(name));
const envio = () => screen.getByLabelText('Enviar los eventos del establecimiento a Google');
const lectura = () => screen.getByLabelText('Ver mis eventos de Google acá (solo vos)');
/** Conectado, la tarjeta está detrás de los tres puntos. */
const abrirMenu = async () => fireEvent.click(await screen.findByRole('button', { name: /^Opciones de Google Calendar/ }));
/** El diálogo de confirmación, encima del resto. */
const confirmar = (name: string) => fireEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name }));

function Donde() {
  const { pathname, search } = useLocation();
  const navigate = useNavigate();
  return (
    <>
      <p data-testid="donde">{pathname + search}</p>
      <button onClick={() => navigate(-1)}>Atrás del navegador</button>
      <button onClick={() => navigate('/calendario')}>Ir al calendario</button>
    </>
  );
}
const donde = () => screen.getByTestId('donde').textContent;

const abrir = (entradas = ['/calendario']) => render(
  <StrictMode>
    <MemoryRouter initialEntries={entradas}>
      <Routes>
        <Route path="/calendario" element={<ProtectedRoute><CalendarioPage /></ProtectedRoute>} />
        <Route path="/calendario/google" element={<ProtectedRoute><GoogleCalendarCallbackPage /></ProtectedRoute>} />
        <Route path="*" element={<p>Otra página</p>} />
      </Routes>
      <Donde />
      <DialogHost />
    </MemoryRouter>
  </StrictMode>);

beforeEach(() => {
  vi.resetAllMocks();
  sessionStorage.clear();
  vi.useFakeTimers({ now: new Date('2026-12-29T15:00:00Z'), toFake: ['Date'] });
  // jsdom no deja espiar `location.assign`.
  vi.stubGlobal('location', { origin: 'http://localhost:3000', assign: irA });
  useDialogStore.setState({ queue: [] });
  useAuthStore.setState({ isAuthenticated: true, email: 'ana@vigia.com', rol: 'PRODUCTOR', token: 'x' });
  useEstablecimientoStore.setState({ selectedId: 7, establecimientos: [{ id: 7, nombre: 'Tres Arroyos', activo: true }] });

  estado = CONECTADO;
  personales = [
    { titulo: 'Turno personal', fecha: '2026-12-18', hora: '18:00' },
    { titulo: 'Almuerzo familiar', fecha: '2026-12-31', hora: '12:00' },
    { titulo: 'Cumpleaños', fecha: '2026-12-31', hora: null },
  ];
  const compartidos = [evento(1, '2026-12-18', '08:00', 'Control'), evento(2, '2026-12-31', '08:00', 'Vacunación')];
  vi.mocked(getEventos).mockImplementation(async (_id, desde, hasta) =>
    compartidos.filter(e => e.fecha >= desde && e.fecha <= hasta));
  api.get.mockImplementation(async (url, config) => {
    if (url === '/google-calendar') return { data: estado };
    if (url !== '/google-calendar/eventos') throw falla(404);
    const { desde, hasta } = config!.params;
    return { data: personales.filter(e => e.fecha >= desde && e.fecha <= hasta) };
  });
});
afterEach(() => { vi.useRealTimers(); vi.unstubAllGlobals(); vi.unstubAllEnvs(); });

describe('Tarjeta de Google Calendar', () => {
  it('si el servidor no la tiene disponible, no hay tarjeta', async () => {
    estado = { ...SIN_CONEXION, estado: 'NO_DISPONIBLE' };
    abrir();
    await within(grilla()).findByRole('button', { name: /Control/ });
    expect(screen.queryByText('Google Calendar')).not.toBeInTheDocument();
  });

  it('si no se pudo consultar, lo dice y deja reintentar', async () => {
    const normal = api.get.getMockImplementation()!;
    api.get.mockRejectedValue(falla(500));
    abrir();
    expect(await screen.findByText(/No se pudo consultar la conexión/)).toBeInTheDocument();
    expect(await within(grilla()).findByRole('button', { name: /Control/ })).toBeInTheDocument();

    api.get.mockImplementation(normal);
    fireEvent.click(within(tarjeta()).getByRole('button', { name: 'Reintentar' }));
    expect(await screen.findByText('CONECTADO · ana@gmail.com')).toBeInTheDocument();
  });

  it('desconectado: "Conectar" explica antes, y "Continuar con Google" va a la dirección que da el servidor', async () => {
    estado = SIN_CONEXION;
    api.post.mockResolvedValue({ data: { url: GOOGLE } });
    abrir();
    expect(await screen.findByText('Recibí los eventos del establecimiento en tu calendario personal.')).toBeInTheDocument();
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument();

    clic('Conectar');
    const dialogo = await screen.findByRole('dialog', { name: 'Conectar Google Calendar' });
    expect(within(dialogo).getAllByRole('listitem')).toHaveLength(3);
    clic('Ahora no');
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    expect(api.post).not.toHaveBeenCalled();

    clic('Conectar');
    await screen.findByRole('dialog');
    clic('Continuar con Google');
    await waitFor(() => expect(irA).toHaveBeenCalledWith(GOOGLE));
    expect(api.post).toHaveBeenCalledWith('/google-calendar/autorizacion', {});
    // Si vuelve con "Atrás", el botón tiene que andar.
    await waitFor(() => expect(boton('Continuar con Google')).toBeEnabled());
  });

  it('una dirección que no es de Google no se sigue', async () => {
    estado = SIN_CONEXION;
    api.post.mockResolvedValue({ data: { url: 'https://accounts.google.com.malo.com/auth' } });
    abrir();
    await screen.findByText(/^Recibí los eventos/);
    clic('Conectar');
    await screen.findByRole('dialog');
    clic('Continuar con Google');

    expect(await screen.findByRole('alert')).toHaveTextContent('No se pudo abrir Google. Probá de nuevo.');
    expect(irA).not.toHaveBeenCalled();
  });

  it('irAGoogle: solo https en accounts.google.com, y un servidor local únicamente en desarrollo', () => {
    const malas = ['http://accounts.google.com/a', 'https://accounts.google.com@malo.com/', 'https://malo.com/',
      'https://accounts.google.com:8443/', 'javascript:alert(1)', 'javascript://localhost/%0Aalert(1)', '/calendario', ''];
    for (const url of malas) expect(() => irAGoogle(url), url).toThrow();
    expect(irA).not.toHaveBeenCalled();

    irAGoogle('http://localhost:9999/auth');
    irAGoogle('http://localhost:3000/auth');
    expect(irA).toHaveBeenCalledTimes(2);

    vi.stubEnv('DEV', false);
    expect(() => irAGoogle('http://localhost:9999/auth')).toThrow();
    irAGoogle(GOOGLE);
    expect(irA).toHaveBeenLastCalledWith(GOOGLE);
  });

  it('conexión vencida: ofrece volver a conectar o desconectar, y no pide los personales', async () => {
    estado = { ...CONECTADO, estado: 'RECONECTAR' };
    abrir();
    expect(await screen.findByText('CONEXIÓN VENCIDA · ana@gmail.com')).toBeInTheDocument();
    expect(within(tarjeta()).getByRole('button', { name: 'Desconectar' })).toBeInTheDocument();
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument();
    expect(screen.queryByText(/Turno personal/)).not.toBeInTheDocument();

    clic('Volver a conectar');
    expect(await screen.findByRole('button', { name: 'Continuar con Google' })).toBeInTheDocument();
  });

  it('un cambio se guarda con las casillas deshabilitadas; si falla vuelve atrás y dice por qué', async () => {
    let responder!: (r: { data: unknown }) => void;
    let fallar!: (err: unknown) => void;
    api.patch.mockImplementation(() => new Promise((ok, mal) => { responder = ok; fallar = mal; }));
    abrir();
    await abrirMenu();
    await screen.findByText('CONECTADO · ana@gmail.com');

    fireEvent.click(envio());
    expect(envio()).not.toBeChecked();
    expect(envio()).toBeDisabled();
    expect(lectura()).toBeDisabled();
    await act(async () => fallar(falla(503, 'Google no responde.')));
    expect(envio()).toBeChecked();
    expect(envio()).toBeEnabled();
    expect(within(tarjeta()).getByRole('alert')).toHaveTextContent('Google no responde.');

    fireEvent.click(envio());
    expect(api.patch).toHaveBeenLastCalledWith('/google-calendar', { envioActivo: false });
    await act(async () => responder({ data: { ...CONECTADO, envioActivo: false, autorizacionUrl: null } }));
    expect(envio()).not.toBeChecked();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('una consulta que salió antes del cambio no lo pisa al llegar después', async () => {
    abrir();
    await abrirMenu();
    await screen.findByText('CONECTADO · ana@gmail.com');
    const normal = api.get.getMockImplementation()!;
    let tardia!: () => void;
    api.get.mockImplementation((url, config) => url === '/google-calendar'
      ? new Promise(ok => { tardia = () => ok({ data: CONECTADO }); }) : normal(url, config));
    fireEvent.focus(window);
    await waitFor(() => expect(tardia).toBeDefined());

    api.patch.mockResolvedValue({ data: { ...CONECTADO, envioActivo: false, autorizacionUrl: null } });
    fireEvent.click(envio());
    await waitFor(() => expect(envio()).toBeEnabled());
    await act(async () => tardia());
    expect(envio()).not.toBeChecked();
  });

  it('ver los personales sin ese permiso: avisa que Google lo va a pedir y recién ahí va', async () => {
    estado = { ...CONECTADO, lecturaActiva: false };
    api.patch.mockResolvedValue({ data: { ...estado, autorizacionUrl: GOOGLE } });
    abrir();
    await abrirMenu();
    await screen.findByText('CONECTADO · ana@gmail.com');
    expect(screen.queryByText(/Turno personal/)).not.toBeInTheDocument();

    fireEvent.click(lectura());
    expect(await screen.findByText('Google te va a pedir un permiso más, para leer tus eventos.')).toBeInTheDocument();
    confirmar('Ahora no');
    await waitFor(() => expect(lectura()).toBeEnabled());
    expect(lectura()).not.toBeChecked();
    expect(irA).not.toHaveBeenCalled();

    fireEvent.click(lectura());
    await screen.findByRole('dialog');
    confirmar('Continuar');
    await waitFor(() => expect(irA).toHaveBeenCalledWith(GOOGLE));
    expect(api.patch).toHaveBeenLastCalledWith('/google-calendar', { lecturaActiva: true });
  });

  it('conectado, la tarjeta está en los tres puntos: se cierra afuera o con Escape, no al usar su diálogo', async () => {
    abrir();
    await abrirMenu();
    const menu = boton('Opciones de Google Calendar');
    expect(tarjeta()).toBeInTheDocument();

    clic('Desconectar');
    const cancelar = within(screen.getByRole('dialog')).getByRole('button', { name: 'Cancelar' });
    fireEvent.mouseDown(cancelar);
    fireEvent.click(cancelar);
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    expect(menu).toHaveAttribute('aria-expanded', 'true');

    fireEvent.keyDown(document.body, { key: 'Escape' });
    expect(screen.queryByRole('region', { name: 'Google Calendar' })).not.toBeInTheDocument();
    expect(menu).toHaveFocus();

    fireEvent.click(menu);
    fireEvent.mouseDown(document.body);
    expect(menu).toHaveAttribute('aria-expanded', 'false');
  });

  it('desconectar pide confirmación, saca los personales y avisa', async () => {
    api.delete.mockResolvedValue({ data: { calendariosEliminados: true } });
    abrir();
    await within(grilla()).findByRole('button', { name: /Turno personal/ });
    await abrirMenu();

    clic('Desconectar');
    expect(screen.getByText(/Se eliminan de tu cuenta de Google.*siguen en VigIA/)).toBeInTheDocument();
    confirmar('Cancelar');
    expect(api.delete).not.toHaveBeenCalled();

    clic('Desconectar');
    confirmar('Desconectar');
    expect(await screen.findByText('Google Calendar desconectado.')).toBeInTheDocument();
    expect(boton('Conectar')).toBeInTheDocument();
    expect(screen.queryByText(/Turno personal/)).not.toBeInTheDocument();
    expect(within(grilla()).getByRole('button', { name: /Control/ })).toBeInTheDocument();
  });

  it('si no se pudieron eliminar los calendarios, dice que puede quedar uno en Google', async () => {
    api.delete.mockResolvedValue({ data: { calendariosEliminados: false } });
    abrir();
    await abrirMenu();
    await screen.findByText('CONECTADO · ana@gmail.com');
    clic('Desconectar');
    confirmar('Desconectar');

    expect(await screen.findByText(/puede haber quedado un calendario "VigIA".*lo podés eliminar desde ahí/)).toBeInTheDocument();
    confirmar('Aceptar');
    expect(boton('Conectar')).toBeInTheDocument();
  });
});

describe('Sin establecimiento', () => {
  const elegirUno = /Seleccioná un establecimiento/;
  beforeEach(() => useEstablecimientoStore.setState({ selectedId: null, establecimientos: [] }));

  it('conectado, se puede desconectar y lo avisa', async () => {
    api.delete.mockResolvedValue({ data: { calendariosEliminados: true } });
    abrir();
    expect(await screen.findByText('CONECTADO · ana@gmail.com')).toBeInTheDocument();
    expect(screen.getByText(elegirUno)).toBeInTheDocument();

    clic('Desconectar');
    confirmar('Desconectar');
    expect(await screen.findByText('Google Calendar desconectado.')).toBeInTheDocument();
    expect(api.delete).toHaveBeenCalledWith('/google-calendar');
    expect(screen.queryByRole('region', { name: 'Google Calendar' })).not.toBeInTheDocument();
  });

  it('con la conexión vencida, también está la tarjeta', async () => {
    estado = { ...CONECTADO, estado: 'RECONECTAR' };
    abrir();
    expect(await screen.findByRole('button', { name: 'Desconectar' })).toBeInTheDocument();
    expect(boton('Volver a conectar')).toBeInTheDocument();
  });

  it('sin conexión no la ofrece', async () => {
    estado = SIN_CONEXION;
    abrir();
    await act(async () => {});
    expect(api.get).toHaveBeenCalledWith('/google-calendar');
    expect(screen.getByText(elegirUno)).toBeInTheDocument();
    expect(screen.queryByText('Google Calendar')).not.toBeInTheDocument();
  });
});

describe('Eventos personales de Google', () => {
  it('uno de varios días ocupa un solo lugar en los próximos, y en la grilla está todos los días', async () => {
    // Empezó ayer: en los próximos entra desde hoy, ya sin hora.
    personales = ['2026-12-28', '2026-12-29', '2026-12-30', '2026-12-31', '2027-01-01'].map((fecha, i) =>
      ({ titulo: 'Viaje', fecha, hora: i ? null : '10:00' }));
    abrir();
    await waitFor(() => expect(within(proximos()).getAllByRole('button').map(b => b.textContent))
      .toEqual(['Mar 29/12 · Todo el díaViajeDesde tu Google Calendar', 'Jue 31/12 · 08:00Vacunación']));
    expect(within(grilla()).getAllByRole('button', { name: /Viaje/ })).toHaveLength(5);
  });

  it('van con borde, mezclados por hora y con los de todo el día primero, en la grilla y en los próximos', async () => {
    abrir();
    const personal = await within(grilla()).findByRole('button', { name: /Turno personal/ });
    expect(personal).toHaveClass('cal-evento-personal');
    expect(personal).toHaveTextContent('18:00 Turno personal, 18 de diciembre, desde tu Google Calendar');
    expect(within(grilla()).getByRole('button', { name: /Control/ })).not.toHaveClass('cal-evento-personal');

    const del31 = within(grilla()).getAllByRole('button', { name: /, 31 de diciembre/ }).map(b => b.textContent!.split(',')[0]);
    expect(del31).toEqual(['Cumpleaños', '08:00 Vacunación', '12:00 Almuerzo familiar']);
    await waitFor(() => expect(within(proximos()).getAllByRole('button').map(b => b.querySelector('strong')!.textContent))
      .toEqual(['Cumpleaños', 'Vacunación', 'Almuerzo familiar']));
    expect(within(proximos()).getAllByText('Desde tu Google Calendar')).toHaveLength(2);
  });

  it('los filtros no los tocan, y el detalle no deja editar ni eliminar', async () => {
    abrir();
    await within(grilla()).findByRole('button', { name: /Turno personal/ });
    for (const tipo of ['Reproductivo', 'Sanitario', 'Manejo']) clic(tipo);
    expect(within(grilla()).queryByRole('button', { name: /Control/ })).not.toBeInTheDocument();
    expect(screen.queryByText(/No hay eventos/)).not.toBeInTheDocument();

    fireEvent.click(within(grilla()).getByRole('button', { name: /Turno personal/ }));
    const detalle = await screen.findByRole('dialog', { name: 'Turno personal' });
    expect(within(detalle).getByText('Vie 18/12 · 18:00')).toBeInTheDocument();
    expect(within(detalle).getByText('Desde tu Google Calendar')).toBeInTheDocument();
    expect(within(detalle).getByText('Evento personal. Solo lo ves vos.')).toBeInTheDocument();
    expect(within(detalle).getAllByRole('button').map(b => b.getAttribute('aria-label'))).toEqual(['Cerrar']);
  });

  it('si no cargan, los de VigIA siguen y la tarjeta lo dice', async () => {
    const normal = api.get.getMockImplementation()!;
    api.get.mockImplementation((url, config) =>
      url === '/google-calendar' ? normal(url, config) : Promise.reject(falla(502)));
    abrir();
    expect(await screen.findByText(/No se pudieron cargar tus eventos de Google/)).toBeInTheDocument();
    expect(within(grilla()).getByRole('button', { name: /Control/ })).toBeInTheDocument();
    expect(within(proximos()).getByRole('button', { name: /Vacunación/ })).toBeInTheDocument();

    api.get.mockImplementation(normal);
    await abrirMenu();
    fireEvent.click(within(tarjeta()).getByRole('button', { name: 'Reintentar' }));
    expect(await within(grilla()).findByRole('button', { name: /Turno personal/ })).toBeInTheDocument();
    await waitFor(() => expect(screen.queryByText(/No se pudieron cargar tus/)).not.toBeInTheDocument());
  });

  it('un 409 vuelve a consultar el estado, que ahora pide reconectar', async () => {
    const normal = api.get.getMockImplementation()!;
    api.get.mockImplementation((url, config) => {
      if (url === '/google-calendar') return normal(url, config);
      estado = { ...CONECTADO, estado: 'RECONECTAR' };
      return Promise.reject(falla(409));
    });
    abrir();
    expect(await screen.findByText(/^CONEXIÓN VENCIDA/)).toBeInTheDocument();
    expect(within(grilla()).getByRole('button', { name: /Control/ })).toBeInTheDocument();
  });

  it('no se guardan en el navegador, y al salir y entrar otro usuario no queda nada', async () => {
    abrir();
    await within(grilla()).findByRole('button', { name: /Turno personal/ });
    const guardado = () => JSON.stringify([{ ...localStorage }, { ...sessionStorage }]);
    expect(guardado()).toContain('vigia-auth');
    expect(guardado()).not.toContain('Turno personal');

    act(() => useAuthStore.getState().logout());
    expect(donde()).toBe('/login');
    expect(screen.queryByText(/Turno personal/)).not.toBeInTheDocument();

    estado = SIN_CONEXION;
    act(() => {
      useAuthStore.getState().login('y', 'beto@vigia.com', 'CAMPERO');
      useEstablecimientoStore.setState({ selectedId: 7 });
    });
    clic('Ir al calendario');
    expect(await within(grilla()).findByRole('button', { name: /Control/ })).toBeInTheDocument();
    expect(await screen.findByRole('button', { name: 'Conectar' })).toBeInTheDocument();
    expect(screen.queryByText(/Turno personal/)).not.toBeInTheDocument();
  });
});

describe('Vuelta de Google', () => {
  // Como si esta pestaña hubiera ido a Google con ese state.
  beforeEach(() => irAGoogle(`${GOOGLE}&state=st4`));

  it('manda el código una sola vez, lo saca de la dirección y avisa en el calendario', async () => {
    let responder!: () => void;
    api.post.mockImplementation(() => new Promise(ok => { responder = () => ok({ data: CONECTADO }); }));
    abrir(['/otra', '/calendario/google?code=c0d&state=st4']);
    expect(screen.getByText('Conectando con Google Calendar…')).toBeInTheDocument();
    expect(donde()).toBe('/calendario/google');

    await act(async () => responder());
    expect(await screen.findByText('Google Calendar conectado.')).toBeInTheDocument();
    expect(donde()).toBe('/calendario');
    expect(api.post).toHaveBeenCalledTimes(1);
    expect(api.post).toHaveBeenCalledWith('/google-calendar/conexion', { code: 'c0d', state: 'st4' });

    // En el historial no queda la vuelta de Google.
    clic('Atrás del navegador');
    expect(donde()).toBe('/otra');
  });

  it('si el servidor rechaza el código, vuelve al calendario y dice por qué', async () => {
    api.post.mockRejectedValue(falla(400, 'El pedido de conexión venció. Volvé a intentarlo.'));
    abrir(['/calendario/google?code=c0d&state=st4']);
    expect(await screen.findByText('El pedido de conexión venció. Volvé a intentarlo.')).toBeInTheDocument();
    await waitFor(() => expect(donde()).toBe('/calendario'));
    expect(api.post).toHaveBeenCalledTimes(1);
    expect(screen.queryByText('Google Calendar conectado.')).not.toBeInTheDocument();
  });

  const AJENA = /^No pudimos comprobar que esta conexión la empezaste vos/;

  it.each(['code=c0d&state=de-otro', 'code=c0d', 'code=c0d&state='])('con "%s" no conecta: pide empezar de nuevo', async query => {
    abrir([`/calendario/google?${query}`]);
    expect(await screen.findByText(AJENA)).toBeInTheDocument();
    await waitFor(() => expect(donde()).toBe('/calendario'));
    expect(api.post).not.toHaveBeenCalled();
  });

  it('un state que esta pestaña no pidió no conecta, y el que pidió sirve una sola vez', async () => {
    api.post.mockResolvedValue({ data: CONECTADO });
    const primera = abrir(['/calendario/google?code=c0d&state=st4']);
    expect(await screen.findByText('Google Calendar conectado.')).toBeInTheDocument();
    primera.unmount();

    abrir(['/calendario/google?code=otro&state=st4']);
    expect(await screen.findByText(AJENA)).toBeInTheDocument();
    expect(api.post).toHaveBeenCalledTimes(1);
  });

  it('si la última ida a Google fue sin state, el de una anterior ya no sirve', async () => {
    irAGoogle(GOOGLE);
    abrir(['/calendario/google?code=c0d&state=st4']);
    expect(await screen.findByText(AJENA)).toBeInTheDocument();
    expect(api.post).not.toHaveBeenCalled();
  });

  it.each([
    ['conectar', SIN_CONEXION, async () => {
      fireEvent.click(await screen.findByRole('button', { name: 'Conectar' }));
      fireEvent.click(await screen.findByRole('button', { name: 'Continuar con Google' }));
    }],
    ['el permiso para leer', { ...CONECTADO, lecturaActiva: false }, async () => {
      await abrirMenu();
      fireEvent.click(lectura());
      await screen.findByRole('dialog');
      confirmar('Continuar');
    }],
  ])('después de ir a Google por %s, la vuelta conecta', async (_por, inicial, ir) => {
    irA.mockClear();
    estado = inicial;
    const url = `${GOOGLE}&state=nuevo`;
    api.post.mockResolvedValue({ data: { url } });
    api.patch.mockResolvedValue({ data: { ...inicial, autorizacionUrl: url } });
    const ida = abrir();
    await ir();
    await waitFor(() => expect(irA).toHaveBeenCalledWith(url));
    ida.unmount();

    abrir(['/calendario/google?code=c0d&state=nuevo']);
    expect(await screen.findByText('Google Calendar conectado.')).toBeInTheDocument();
    expect(api.post).toHaveBeenLastCalledWith('/google-calendar/conexion', { code: 'c0d', state: 'nuevo' });
  });

  it.each(['error=access_denied&state=st4', ''])('con "%s" vuelve sin mandar nada ni alarmar', async query => {
    abrir([`/calendario/google?${query}`]);
    await waitFor(() => expect(donde()).toBe('/calendario'));
    await within(grilla()).findByRole('button', { name: /Control/ });
    expect(api.post).not.toHaveBeenCalled();
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });

  it('otro error de Google sí se avisa', async () => {
    abrir(['/calendario/google?error=server_error']);
    expect(await screen.findByText('Google no completó la conexión. Probá de nuevo.')).toBeInTheDocument();
    await waitFor(() => expect(donde()).toBe('/calendario'));
    expect(api.post).not.toHaveBeenCalled();
  });

  it('sin sesión va a iniciar sesión y no manda el código', () => {
    useAuthStore.setState({ isAuthenticated: false, rol: null, token: null });
    abrir(['/calendario/google?code=c0d&state=st4']);
    expect(donde()).toBe('/login');
    expect(api.post).not.toHaveBeenCalled();
  });
});
