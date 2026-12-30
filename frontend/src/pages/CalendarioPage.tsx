import { useCallback, useEffect, useRef, useState, type FormEvent, type RefObject } from 'react';
import { Form, Modal, Offcanvas, Toast } from 'react-bootstrap';
import { useLocation, useNavigate } from 'react-router-dom';
import {
  crearEvento, editarEvento, eliminarEvento, getEventos,
  type Evento, type EventoDatos, type TipoEvento,
} from '../api/eventosApi';
import {
  getEstadoGoogle, getEventosPersonales, type EstadoGoogle, type EventoPersonal,
} from '../api/googleCalendarApi';
import GoogleCalendarCard from '../components/GoogleCalendarCard';
import { useEstablecimientoStore } from '../store/establecimientoStore';
import { showAlert, showConfirm } from '../store/dialogStore';
import {
  DIAS, cuando, diaYMes, diasDeLaGrilla, hoyEnArgentina, nombreDelMes, sinContinuaciones, sumarDias, sumarMeses,
} from '../utils/calendario';
import { mensajeDeError } from '../utils/errores';
import './DashboardPage.css'; // .dash-empty
import './CalendarioPage.css';

const TIPOS: Record<TipoEvento, string> = { REPRODUCTIVO: 'Reproductivo', SANITARIO: 'Sanitario', MANEJO: 'Manejo' };
const TODOS = Object.keys(TIPOS) as TipoEvento[];
const PROXIMOS = 4;
const DE_GOOGLE = 'Desde tu Google Calendar';
const YA_NO_ESTA = 'Otra persona eliminó este evento o le cambió la fecha.';

const statusDe = (err: unknown) => (err as { response?: { status?: number } } | null)?.response?.status;

/** Los del establecimiento y los personales, mezclados. Dentro de un día van primero los de todo el día. */
const enOrden = (eventos: Evento[], personales: EventoPersonal[] | null): (Evento | EventoPersonal)[] =>
  [...eventos, ...personales ?? []]
    .sort((a, b) => (a.fecha + (a.hora ?? '')).localeCompare(b.fecha + (b.hora ?? '')));

/**
 * Los eventos de un rango. `dueno` es de quién son: el establecimiento o la cuenta de Google; con null no pide nada.
 * Lo que llega para otro dueño u otro rango no se muestra nunca.
 */
function useEventos<D extends number | string, T>(
  pedir: (dueno: D, desde: string, hasta: string) => Promise<T[]>,
  dueno: D | null, desde: string, hasta: string, version: number,
) {
  const clave = `${dueno}|${desde}|${hasta}`;
  const [respuesta, setRespuesta] =
    useState<{ clave: string; version: number; eventos: T[] | null; error: string | null } | null>(null);

  useEffect(() => {
    if (!dueno) return;
    let vigente = true;
    pedir(dueno, desde, hasta)
      .then(eventos => { if (vigente) setRespuesta({ clave, version, eventos, error: null }); })
      .catch(err => {
        if (!vigente) return;
        const error = mensajeDeError(err, 'No se pudieron cargar los eventos.');
        // Si falla una recarga, lo que ya se veía de este mismo rango queda, con el aviso.
        setRespuesta(r => ({ clave, version, eventos: r?.clave === clave ? r.eventos : null, error }));
      });
    return () => { vigente = false; };
  }, [pedir, dueno, desde, hasta, clave, version]);

  const actual = respuesta?.clave === clave ? respuesta : null;
  const eventos = actual?.eventos ?? null;
  // Al reintentar, el error anterior se va hasta que haya respuesta.
  const error = actual?.version === version ? actual.error : null;
  return { eventos, error, cargando: !eventos && !error };
}

/** La conexión del usuario con Google. `google` es null hasta la primera respuesta. */
function useGoogle(version: number) {
  const [google, setGoogle] = useState<EstadoGoogle | null>(null);
  const [error, setError] = useState(false);
  const turno = useRef(0);

  // Una consulta que salió antes de un cambio (volver a la pestaña ya dispara una) no lo pisa al llegar después.
  const cambiar = useCallback((nuevo: EstadoGoogle) => { turno.current++; setGoogle(nuevo); }, []);
  const consultar = useCallback(() => {
    const mio = ++turno.current;
    getEstadoGoogle()
      .then(estado => { if (mio === turno.current) { setGoogle(estado); setError(false); } })
      .catch(() => { if (mio === turno.current) setError(true); });
  }, []);
  useEffect(consultar, [consultar, version]);

  return { google, error, cambiar, consultar };
}

/** Calendario compartido: lo que crea un miembro lo ve todo el establecimiento. */
export default function CalendarioPage() {
  const establecimientoId = useEstablecimientoStore(s => s.selectedId);
  const nombre = useEstablecimientoStore(s => s.establecimientos.find(e => e.id === s.selectedId)?.nombre);

  const hoy = hoyEnArgentina();
  const [mes, setMes] = useState(() => hoy.slice(0, 7));
  const [tipos, setTipos] = useState(TODOS);
  const [version, setVersion] = useState(0);
  const recargar = () => setVersion(v => v + 1);

  const dias = diasDeLaGrilla(mes);
  const grilla = useEventos(getEventos, establecimientoId, dias[0], dias[dias.length - 1], version);
  const proximos = useEventos(getEventos, establecimientoId, hoy, sumarDias(hoy, 365), version);

  const { google, error: errorGoogle, cambiar: cambiarGoogle, consultar: consultarGoogle } = useGoogle(version);
  const cuentaGoogle = google?.estado === 'CONECTADO' && google.lecturaActiva ? google.email ?? 'google' : null;
  const pedirPersonales = useCallback(async (_cuenta: string, desde: string, hasta: string) => {
    try {
      return await getEventosPersonales(desde, hasta);
    } catch (err) {
      // El permiso ya no sirve: el estado nuevo lo dice y ofrece reconectar.
      if (statusDe(err) === 409) consultarGoogle();
      throw err;
    }
  }, [consultarGoogle]);
  const personalesGrilla = useEventos(pedirPersonales, cuentaGoogle, dias[0], dias[dias.length - 1], version);
  const personalesProximos = useEventos(pedirPersonales, cuentaGoogle, hoy, sumarDias(hoy, 365), version);

  // `evento`, `detalle` y `fecha` quedan puestos al cerrar: el panel los sigue mostrando mientras sale.
  const [vista, setVista] = useState<'form' | 'detalle' | null>(null);
  const [evento, setEvento] = useState<Evento | null>(null);
  const [detalle, setDetalle] = useState<Evento | EventoPersonal | null>(null);
  const [fecha, setFecha] = useState(hoy);
  const [ocupado, setOcupado] = useState(false);
  const [error, setError] = useState<string | null>(null);

  // Al volver de Google el aviso viene con la navegación. Se saca del historial para que no reaparezca al recargar.
  const { state } = useLocation();
  const navigate = useNavigate();
  const avisoInicial = (state as { aviso?: string } | null)?.aviso ?? null;
  const [aviso, setAviso] = useState(avisoInicial ? { clave: 0, texto: avisoInicial } : null);
  // Toast solo arranca su tiempo al montarse: con otra clave, cada aviso tiene el suyo, aunque diga lo mismo.
  const avisar = (texto: string) => setAviso(a => ({ clave: (a?.clave ?? 0) + 1, texto }));
  useEffect(() => {
    if (avisoInicial) navigate('/calendario', { replace: true, state: null });
  }, [avisoInicial, navigate]);

  const tituloRef = useRef<HTMLInputElement>(null);
  const mesRef = useRef<HTMLHeadingElement>(null);
  const editarAlSalir = useRef(false);
  const focoAlMes = useRef(false);
  const [salidas, setSalidas] = useState(0);

  useEffect(() => {
    let espera: ReturnType<typeof setTimeout>;
    // Volver a la pestaña dispara los dos eventos: una sola recarga.
    const alVolver = () => {
      if (document.visibilityState === 'hidden') return;
      clearTimeout(espera);
      espera = setTimeout(() => setVersion(v => v + 1), 50);
    };
    window.addEventListener('focus', alVolver);
    document.addEventListener('visibilitychange', alVolver);
    return () => {
      clearTimeout(espera);
      window.removeEventListener('focus', alVolver);
      document.removeEventListener('visibilitychange', alVolver);
    };
  }, []);

  // Al cerrarse, el panel devuelve el foco al botón que lo abrió. Si ese botón ya no está (otro mes, evento
  // eliminado) el foco se perdería: va al nombre del mes.
  useEffect(() => {
    if (!salidas) return;
    if (focoAlMes.current || document.activeElement === document.body) mesRef.current?.focus();
    focoAlMes.current = false;
  }, [salidas]);

  const tarjetaGoogle = (google || errorGoogle) && (
    <GoogleCalendarCard google={google} onCambio={cambiarGoogle} onAviso={avisar} onReintentar={recargar}
      sinEventos={!!(personalesGrilla.error || personalesProximos.error)} />
  );
  const zonaDeAvisos = (
    <div role="status" className="cal-toast-zona">
      {aviso && (
        <Toast key={aviso.clave} onClose={() => setAviso(null)} delay={6000} autohide role={undefined}
          aria-live={undefined} className="cal-toast">
          <span>{aviso.texto}</span>
          <button type="button" className="cal-link" onClick={() => setAviso(null)}>Cerrar</button>
        </Toast>
      )}
    </div>
  );

  if (!establecimientoId) {
    return (
      <div className="cal-page">
        <div className="dash-empty">
          <i className="bi bi-info-circle me-2" />
          Seleccioná un establecimiento en la barra de navegación.
        </div>
        {/* Quien se quedó sin establecimiento tiene que poder desconectar su cuenta. */}
        {(google?.estado === 'CONECTADO' || google?.estado === 'RECONECTAR') && (
          <div className="cal-google-solo">{tarjetaGoogle}</div>
        )}
        {zonaDeAvisos}
      </div>
    );
  }

  const filtrar = (eventos: Evento[] | null) => eventos?.filter(e => tipos.includes(e.tipo)) ?? [];
  // Los filtros son por tipo, y los personales no tienen.
  const delMes = enOrden(filtrar(grilla.eventos), personalesGrilla.eventos);
  const siguientes = enOrden(filtrar(proximos.eventos), sinContinuaciones(personalesProximos.eventos ?? []))
    .slice(0, PROXIMOS);
  const alternar = (t: TipoEvento) => setTipos(ts => ts.includes(t) ? ts.filter(x => x !== t) : [...ts, t]);

  // Las listas se recargan con el detalle abierto: muestra y edita la copia más nueva, no la que se tocó.
  const tocado = detalle && 'id' in detalle ? detalle : null;
  const copias = [...grilla.eventos ?? [], ...proximos.eventos ?? []].filter(e => e.id === tocado?.id);
  const compartido = copias.length ? copias.reduce((a, b) => b.version > a.version ? b : a) : tocado;
  const yaNoEsta = !!tocado && !!grilla.eventos && !!proximos.eventos && !copias.length;
  const enDetalle = compartido ?? detalle;

  const abrirForm = (dia: string, aEditar: Evento | null = null) => {
    setEvento(aEditar);
    setFecha(dia);
    setError(null);
    setVista('form');
  };
  const abrirDetalle = (e: Evento | EventoPersonal) => { setDetalle(e); setVista('detalle'); };
  const cerrar = () => { if (!ocupado) setVista(null); };
  const enfocarTitulo = () => {
    // Si durante la animación ya pasó a otro campo, lo que escribe no tiene que terminar en el título.
    const titulo = tituloRef.current;
    if (!titulo?.form?.contains(document.activeElement)) titulo?.focus();
  };

  const guardar = async (datos: EventoDatos) => {
    setOcupado(true);
    setError(null);
    try {
      const guardado = evento
        ? await editarEvento(evento.id, { ...datos, version: evento.version })
        : await crearEvento(establecimientoId, datos);
      focoAlMes.current = !!evento;
      setVista(null);
      setMes(guardado.fecha.slice(0, 7));
      setTipos(ts => ts.includes(guardado.tipo) ? ts : [...ts, guardado.tipo]);
      avisar(evento ? 'Cambios guardados.' : 'Evento compartido con el establecimiento.');
      recargar();
    } catch (err) {
      const mensaje = mensajeDeError(err, 'No se pudo guardar el evento.');
      const status = statusDe(err);
      if (evento && (status === 409 || status === 404)) {
        // Otro lo cambió o lo eliminó: reintentar con esta versión fallaría siempre.
        recargar();
        await showAlert(mensaje, { variant: 'error' });
        setVista(null);
      } else {
        setError(mensaje);
      }
    } finally {
      setOcupado(false);
    }
  };

  const eliminar = async (e: Evento) => {
    const seguro = await showConfirm(`¿Eliminar "${e.titulo}"? Deja de verlo todo el establecimiento.`,
      { title: 'Eliminar evento', confirmText: 'Eliminar', danger: true });
    if (!seguro) return;
    setOcupado(true);
    try {
      await eliminarEvento(e.id);
      focoAlMes.current = true;
      avisar('Evento eliminado.');
    } catch (err) {
      await showAlert(mensajeDeError(err, 'No se pudo eliminar el evento.'), { variant: 'error' });
    } finally {
      setOcupado(false);
      setVista(null);
      recargar();
    }
  };

  const alSalirDelDetalle = () => {
    setSalidas(n => n + 1);
    // Recién acá: con los dos paneles a la vez, el detalle le saca el foco al formulario al irse.
    if (editarAlSalir.current && compartido) {
      if (yaNoEsta) avisar(YA_NO_ESTA);
      else abrirForm(compartido.fecha, compartido);
    }
    editarAlSalir.current = false;
  };

  return (
    <div className="cal-page">
      <div className="cal-contenido">
        <div className="cal-fila">
          <div>
            <h1 className="cal-titulo">Calendario</h1>
            <p className="cal-subtitulo">
              {nombre && `${nombre} · `}Los eventos que creás los ve todo el establecimiento.
            </p>
          </div>
          <button type="button" className="cal-btn cal-btn-lima" onClick={() => abrirForm(hoy)}>Nuevo evento</button>
        </div>

        <div className="cal-fila">
          <div className="cal-nav">
            <button type="button" className="cal-flecha" aria-label="Mes anterior" onClick={() => setMes(sumarMeses(mes, -1))}>
              <i className="bi bi-chevron-left" aria-hidden="true" />
            </button>
            <button type="button" className="cal-flecha" aria-label="Mes siguiente" onClick={() => setMes(sumarMeses(mes, 1))}>
              <i className="bi bi-chevron-right" aria-hidden="true" />
            </button>
            <button type="button" className="cal-hoy" onClick={() => setMes(hoy.slice(0, 7))}>Hoy</button>
            <h2 ref={mesRef} tabIndex={-1} className="cal-mes" aria-live="polite">{nombreDelMes(mes)}</h2>
          </div>
          <div role="group" aria-label="Filtrar por tipo" className="cal-filtros">
            {TODOS.map(t => (
              <button key={t} type="button" aria-pressed={tipos.includes(t)} onClick={() => alternar(t)}
                className={`cal-chip${tipos.includes(t) ? ' active' : ''}`}>
                {TIPOS[t]}
              </button>
            ))}
          </div>
        </div>

        {grilla.error && (
          <div role="alert" className="cal-error">
            <span>{grilla.error}</span>
            <button type="button" className="cal-link" onClick={recargar}>Reintentar</button>
          </div>
        )}

        <div className="cal-cuerpo">
          <section className="cal-grilla-card" aria-label={`Eventos de ${nombreDelMes(mes)}`} aria-busy={grilla.cargando}>
            <div className="cal-grilla-ancho">
              <div className="cal-semana" aria-hidden="true">{DIAS.map(d => <span key={d}>{d}</span>)}</div>
              <div className="cal-grilla">
                {dias.map(dia => (
                  <div key={dia} className={`cal-dia${dia.startsWith(mes) ? '' : ' cal-dia-fuera'}`}>
                    <button type="button" className="cal-numero" aria-label={`Crear evento el ${diaYMes(dia)}`}
                      aria-current={dia === hoy ? 'date' : undefined} onClick={() => abrirForm(dia)}>
                      {Number(dia.slice(8))}
                    </button>
                    {delMes.filter(e => e.fecha === dia).map((e, i) => (
                      <button key={'id' in e ? e.id : `personal-${i}`} type="button" onClick={() => abrirDetalle(e)}
                        className={`cal-evento${'id' in e ? '' : ' cal-evento-personal'}`}>
                        {e.hora && <strong>{e.hora} </strong>}{e.titulo}
                        <span className="visually-hidden">, {diaYMes(dia)}{!('id' in e) && ', desde tu Google Calendar'}</span>
                      </button>
                    ))}
                  </div>
                ))}
              </div>
            </div>
            {grilla.cargando ? <p role="status" className="cal-vacio">Cargando eventos…</p>
              : grilla.eventos && delMes.length === 0 && (
                <p className="cal-vacio">
                  {grilla.eventos.length ? 'No hay eventos con esos filtros.' : 'No hay eventos en este mes.'}
                </p>
              )}
          </section>

          <aside className="cal-lateral">
            {tarjetaGoogle}
            <section className="cal-proximos" aria-labelledby="cal-proximos-titulo">
              <h2 id="cal-proximos-titulo">Próximos eventos</h2>
              {proximos.error && (
                <p className="cal-proximos-vacio">
                  No se pudieron cargar. <button type="button" className="cal-link" onClick={recargar}>Reintentar</button>
                </p>
              )}
              {proximos.cargando ? <p className="cal-proximos-vacio">Cargando…</p>
                : proximos.eventos && siguientes.length === 0 && (
                  <p className="cal-proximos-vacio">
                    {proximos.eventos.length ? 'No hay eventos con esos filtros.' : 'No hay eventos próximos.'}
                  </p>
                )}
              {siguientes.map((e, i) => {
                const lugar = 'id' in e ? e.lugar : DE_GOOGLE;
                return (
                  <button key={'id' in e ? e.id : `personal-${i}`} type="button" className="cal-proximo"
                    onClick={() => abrirDetalle(e)}>
                    <span>{cuando(e)}</span>
                    <strong>{e.titulo}</strong>
                    {lugar && <span>{lugar}</span>}
                  </button>
                );
              })}
            </section>
          </aside>
        </div>
      </div>

      {zonaDeAvisos}

      <Offcanvas show={vista === 'form'} onHide={cerrar} placement="end" className="cal-drawer"
        aria-labelledby="cal-form-titulo" onEntered={enfocarTitulo}
        onExited={() => setSalidas(n => n + 1)}>
        <Formulario evento={evento} fecha={fecha} nombre={nombre} ocupado={ocupado} error={error}
          tituloRef={tituloRef} onGuardar={guardar} onCerrar={cerrar} />
      </Offcanvas>

      <Modal show={vista === 'detalle'} onHide={cerrar} onExited={alSalirDelDetalle} centered
        className="cal-detalle" backdropClassName="cal-detalle-fondo" aria-labelledby="cal-detalle-titulo">
        {enDetalle && (
          <>
            <p className="cal-detalle-cuando">{cuando(enDetalle)}</p>
            <h2 id="cal-detalle-titulo">{enDetalle.titulo}</h2>
            {/* Solo mientras está abierto: al eliminarlo uno mismo, la recarga llega antes de que termine de cerrarse. */}
            {yaNoEsta && vista === 'detalle' ? (
              <p role="alert" className="cal-detalle-compartido">{YA_NO_ESTA}</p>
            ) : compartido ? (
              <>
                {compartido.lugar && <p className="cal-detalle-lugar">{compartido.lugar}</p>}
                <p className="cal-detalle-compartido">Compartido con todo el establecimiento.</p>
                {compartido.puedeEditar && (
                  <div className="cal-detalle-acciones">
                    <button type="button" className="cal-btn cal-btn-borde" disabled={ocupado}
                      onClick={() => { editarAlSalir.current = true; cerrar(); }}>Editar</button>
                    <button type="button" className="cal-btn cal-btn-peligro" disabled={ocupado}
                      onClick={() => eliminar(compartido)}>Eliminar</button>
                  </div>
                )}
              </>
            ) : (
              <>
                <p className="cal-detalle-lugar">{DE_GOOGLE}</p>
                <p className="cal-detalle-compartido">Evento personal. Solo lo ves vos.</p>
              </>
            )}
            <button type="button" className="cal-btn cal-btn-borde" disabled={ocupado} onClick={cerrar}>Cerrar</button>
          </>
        )}
      </Modal>
    </div>
  );
}

/** Alta (sin `evento`) o edición. Se monta de nuevo cada vez que se abre el panel. */
function Formulario({ evento, fecha: fechaInicial, nombre, ocupado, error, tituloRef, onGuardar, onCerrar }: {
  evento: Evento | null; fecha: string; nombre?: string; ocupado: boolean; error: string | null;
  tituloRef: RefObject<HTMLInputElement | null>; onGuardar: (datos: EventoDatos) => void; onCerrar: () => void;
}) {
  const [titulo, setTitulo] = useState(evento?.titulo ?? '');
  const [fecha, setFecha] = useState(fechaInicial);
  const [hora, setHora] = useState(evento ? evento.hora ?? '' : '08:00');
  const [todoElDia, setTodoElDia] = useState(!!evento && !evento.hora);
  const [tipo, setTipo] = useState<TipoEvento | ''>(evento?.tipo ?? '');
  const [lugar, setLugar] = useState(evento?.lugar ?? '');
  const [incompleto, setIncompleto] = useState(false);

  const enviar = (ev: FormEvent) => {
    ev.preventDefault();
    if (!titulo.trim() || !fecha || !tipo) { setIncompleto(true); return; }
    setIncompleto(false);
    onGuardar({ titulo: titulo.trim(), fecha, hora: todoElDia ? null : hora || null, tipo, lugar: lugar.trim() || null });
  };

  return (
    // Sin noValidate ni required: lo que falta lo dice el mensaje de abajo; una hora a medio escribir (que si no
    // se guardaría como "todo el día") o un año imposible los frena el navegador.
    <form className="cal-form" onSubmit={enviar}>
      <div className="cal-form-head">
        <h2 id="cal-form-titulo">{evento ? 'Editar evento' : 'Nuevo evento'}</h2>
        <button type="button" className="cal-cerrar" aria-label="Cerrar" onClick={onCerrar}>
          <i className="bi bi-x-lg" aria-hidden="true" />
        </button>
      </div>
      <Form.Group controlId="cal-titulo">
        <Form.Label>Título</Form.Label>
        <Form.Control ref={tituloRef} value={titulo} onChange={e => setTitulo(e.target.value)} maxLength={120}
          aria-required placeholder="Ej.: Vacunación del rodeo" />
      </Form.Group>
      <div className="cal-form-fila">
        <Form.Group controlId="cal-fecha">
          <Form.Label>Fecha</Form.Label>
          <Form.Control type="date" value={fecha} onChange={e => setFecha(e.target.value)} aria-required
            min="2000-01-01" max="2099-12-31" />
        </Form.Group>
        <Form.Group controlId="cal-hora">
          <Form.Label>Hora</Form.Label>
          {/* key: vaciarlo no borra lo que quedó a medio escribir; montarlo de nuevo, sí. */}
          <Form.Control key={String(todoElDia)} type="time" value={todoElDia ? '' : hora} disabled={todoElDia}
            onChange={e => setHora(e.target.value)} />
        </Form.Group>
      </div>
      <Form.Check id="cal-todo-el-dia" type="checkbox" label="Todo el día" checked={todoElDia}
        onChange={e => { setTodoElDia(e.target.checked); setHora(h => h || '08:00'); }} />
      <Form.Group controlId="cal-tipo">
        <Form.Label>Tipo</Form.Label>
        <Form.Select value={tipo} onChange={e => setTipo(e.target.value as TipoEvento | '')} aria-required>
          <option value="">Seleccioná un tipo</option>
          {TODOS.map(t => <option key={t} value={t}>{TIPOS[t]}</option>)}
        </Form.Select>
      </Form.Group>
      <Form.Group controlId="cal-lugar">
        <Form.Label>Lugar (opcional)</Form.Label>
        <Form.Control value={lugar} onChange={e => setLugar(e.target.value)} maxLength={120}
          placeholder="Ej.: Manga, Potrero 3" />
      </Form.Group>
      <p className="cal-nota">
        Se comparte con <strong>todo el establecimiento</strong>: productores, veterinarios y
        camperos{nombre && ` de ${nombre}`}.
      </p>
      {(incompleto || error) && (
        <p role="alert" className="cal-form-error">{incompleto ? 'Completá el título, la fecha y el tipo.' : error}</p>
      )}
      <button type="submit" className="cal-btn cal-btn-lima" disabled={ocupado}>
        {evento ? 'Guardar cambios' : 'Crear y compartir'}
      </button>
      <button type="button" className="cal-btn cal-btn-borde" disabled={ocupado} onClick={onCerrar}>Cancelar</button>
    </form>
  );
}
