import { useCallback, useEffect, useRef, useState, type FormEvent, type KeyboardEvent, type ReactNode, type RefObject } from 'react';
import { Button, Form, Modal, Offcanvas, Toast } from 'react-bootstrap';
import { useLocation, useNavigate } from 'react-router-dom';
import {
  crearEvento, editarEvento, eliminarEvento, getEventos,
  type Evento, type EventoDatos, type TipoEvento,
} from '../api/eventosApi';
import {
  getEstadoGoogle, getEventosPersonales, type EstadoGoogle, type EventoPersonal,
} from '../api/googleCalendarApi';
import GoogleCalendarCard from '../components/GoogleCalendarCard';
import DateRangeCalendar from '../components/heatmap/DateRangeCalendar';
import '../components/heatmap/heatmap.css';
import { useEstablecimientoStore } from '../store/establecimientoStore';
import { showAlert, showConfirm } from '../store/dialogStore';
import {
  DIAS, cuando, diaYMes, diasDeLaGrilla, hoyEnArgentina, nombreDelMes, sinContinuaciones, sumarDias, sumarMeses,
} from '../utils/calendario';
import { mensajeDeError } from '../utils/errores';
import './DashboardPage.css'; // .dash-empty
import './EstablecimientosPage.css'; // .btn-vigia-success
import './CalendarioPage.css';

const TIPOS: Record<TipoEvento, string> = { REPRODUCTIVO: 'Reproductivo', SANITARIO: 'Sanitario', MANEJO: 'Manejo' };
// Los mismos de los filtros de AlertSidebar.
const ICONOS: Record<TipoEvento, string> = {
  REPRODUCTIVO: 'bi-calendar-heart', SANITARIO: 'bi-plus-circle', MANEJO: 'bi-geo-alt-fill',
};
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
  // `fecha` es además el día elegido, el que se marca en la grilla.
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

  const sinPersonales = !!(personalesGrilla.error || personalesProximos.error);
  const conectado = google?.estado === 'CONECTADO';
  const tarjetaGoogle = (google || errorGoogle) && (
    <GoogleCalendarCard google={google} onCambio={cambiarGoogle} onAviso={avisar} onReintentar={recargar}
      sinEventos={sinPersonales} />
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
        <h1 className="cal-titulo">Calendario</h1>

        <div className="cal-fila">
          <div className="cal-nav">
            <button type="button" aria-label="Mes anterior" onClick={() => setMes(sumarMeses(mes, -1))}>
              <i className="bi bi-chevron-left" aria-hidden="true" />
            </button>
            <h2 ref={mesRef} tabIndex={-1} className="cal-mes" aria-live="polite">{nombreDelMes(mes)}</h2>
            <button type="button" aria-label="Mes siguiente" onClick={() => setMes(sumarMeses(mes, 1))}>
              <i className="bi bi-chevron-right" aria-hidden="true" />
            </button>
          </div>
          <div role="group" aria-label="Filtrar por tipo" className="cal-filtros">
            {TODOS.map(t => (
              <button key={t} type="button" aria-pressed={tipos.includes(t)} onClick={() => alternar(t)}
                className={tipos.includes(t) ? 'active' : undefined}>
                <i className={`bi ${ICONOS[t]}`} aria-hidden="true" /> {TIPOS[t]}
              </button>
            ))}
          </div>
          <div className="cal-acciones">
            <Button className="btn-vigia-success" onClick={() => abrirForm(hoy)}>
              <i className="bi bi-plus-lg" aria-hidden="true" /> Nuevo evento
            </Button>
            {conectado && <MenuGoogle conError={sinPersonales}>{tarjetaGoogle}</MenuGoogle>}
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
                    <button type="button" className={`cal-numero${dia === fecha ? ' cal-numero-elegido' : ''}`} aria-label={`Crear evento el ${diaYMes(dia)}`}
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
            {!conectado && tarjetaGoogle}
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
        <Formulario evento={evento} fecha={fecha} ocupado={ocupado} error={error}
          tituloRef={tituloRef} onGuardar={guardar} onCerrar={cerrar} />
      </Offcanvas>

      <Modal show={vista === 'detalle'} onHide={cerrar} onExited={alSalirDelDetalle} centered
        className="cal-detalle" backdropClassName="cal-detalle-fondo" aria-labelledby="cal-detalle-titulo">
        {enDetalle && (
          <>
            <div className="cal-detalle-head">
              <h2 id="cal-detalle-titulo">{enDetalle.titulo}</h2>
              <div className="cal-detalle-acciones">
                {compartido?.puedeEditar && !(yaNoEsta && vista === 'detalle') && (
                  <>
                    <button type="button" aria-label="Editar" title="Editar" disabled={ocupado}
                      onClick={() => { editarAlSalir.current = true; cerrar(); }}>
                      <i className="bi bi-pencil" aria-hidden="true" />
                    </button>
                    <button type="button" aria-label="Eliminar" title="Eliminar" className="cal-detalle-eliminar"
                      disabled={ocupado} onClick={() => eliminar(compartido)}>
                      <i className="bi bi-trash" aria-hidden="true" />
                    </button>
                  </>
                )}
                <button type="button" aria-label="Cerrar" title="Cerrar" disabled={ocupado} onClick={cerrar}>
                  <i className="bi bi-x-lg" aria-hidden="true" />
                </button>
              </div>
            </div>
            <p className="cal-detalle-dato"><i className="bi bi-clock" aria-hidden="true" /><span>{cuando(enDetalle)}</span></p>
            {/* Solo mientras está abierto: al eliminarlo uno mismo, la recarga llega antes de que termine de cerrarse. */}
            {yaNoEsta && vista === 'detalle' ? (
              <p role="alert" className="cal-detalle-nota">{YA_NO_ESTA}</p>
            ) : compartido ? (
              <>
                {compartido.lugar && (
                  <p className="cal-detalle-dato"><i className="bi bi-geo-alt" aria-hidden="true" /><span>{compartido.lugar}</span></p>
                )}
                <p className="cal-detalle-dato">
                  <i className={`bi ${ICONOS[compartido.tipo]}`} aria-hidden="true" /><span>{TIPOS[compartido.tipo]}</span>
                </p>
                {compartido.descripcion && (
                  <p className="cal-detalle-dato cal-detalle-descripcion">
                    <i className="bi bi-text-left" aria-hidden="true" /><span>{compartido.descripcion}</span>
                  </p>
                )}
              </>
            ) : (
              <>
                <p className="cal-detalle-dato"><i className="bi bi-google" aria-hidden="true" /><span>{DE_GOOGLE}</span></p>
                <p className="cal-detalle-nota">Evento personal. Solo lo ves vos.</p>
              </>
            )}
          </>
        )}
      </Modal>
    </div>
  );
}

// DateRangeCalendar trabaja con la medianoche local de cada día.
const aMedianoche = (fecha: string) => {
  const [anio, mes, dia] = fecha.split('-').map(Number);
  return new Date(anio, mes - 1, dia).getTime();
};
const aTexto = (t: number) => {
  const d = new Date(t);
  return [d.getFullYear(), d.getMonth() + 1, d.getDate()].map(n => String(n).padStart(2, '0')).join('-');
};

/** La fecha se escribe o se elige en el mismo calendario del historial clínico, en lugar del que trae el navegador. */
function CampoFecha({ fecha, onCambio }: { fecha: string; onCambio: (fecha: string) => void }) {
  const [abierto, setAbierto] = useState(false);
  const inputRef = useRef<HTMLInputElement>(null);
  // En pantallas táctiles, tocar el campo abriría igual el selector del sistema: de solo lectura, no.
  const [tactil] = useState(() => !!window.matchMedia?.('(pointer: coarse)').matches);
  const dia = aMedianoche(fecha || hoyEnArgentina());

  const teclas = (e: KeyboardEvent) => {
    if (e.key === 'Escape' && abierto) {
      e.stopPropagation(); // cierra solo el calendario, no el panel
      setAbierto(false);
      inputRef.current?.focus();
    } else if (e.target === inputRef.current && (e.key === ' ' || e.key === 'F4' || (e.altKey && e.key === 'ArrowDown'))) {
      e.preventDefault(); // los atajos del selector del navegador
      setAbierto(true);
    }
  };

  return (
    <Form.Group controlId="cal-fecha" onKeyDown={teclas}
      onBlur={e => { if (!e.currentTarget.contains(e.relatedTarget)) setAbierto(false); }}>
      <Form.Label>Fecha</Form.Label>
      <div className="cal-fecha-campo">
        <Form.Control ref={inputRef} type="date" value={fecha} onChange={e => onCambio(e.target.value)} aria-required
          min="2000-01-01" max="2099-12-31" readOnly={tactil}
          onClick={e => { e.preventDefault(); setAbierto(true); }} />
        <button type="button" aria-label="Abrir calendario" aria-expanded={abierto}
          onClick={() => { inputRef.current?.focus(); setAbierto(a => !a); }}>
          <i className="bi bi-calendar3" aria-hidden="true" />
        </button>
      </div>
      {abierto && (
        // tabIndex: un clic entre los días no le saca el foco al campo, que lo cerraría.
        <div className="hm-panel cal-fecha-pop" tabIndex={-1}>
          <DateRangeCalendar key={dia} single from={dia} to={dia}
            onChange={t => { onCambio(aTexto(t)); setAbierto(false); inputRef.current?.focus(); }} />
        </div>
      )}
    </Form.Group>
  );
}

/** Los tres puntos que, con la cuenta conectada, guardan la tarjeta de Google. */
function MenuGoogle({ conError, children }: { conError: boolean; children: ReactNode }) {
  const [abierto, setAbierto] = useState(false);
  const menuRef = useRef<HTMLDivElement>(null);
  const botonRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (!abierto) return;
    // Los diálogos que abre la tarjeta quedan fuera del menú, pero usarlos no lo cierra.
    const alTocar = (e: MouseEvent) => {
      const donde = e.target as Element;
      if (!menuRef.current?.contains(donde) && !donde.closest('.modal')) setAbierto(false);
    };
    const alTeclear = (e: globalThis.KeyboardEvent) => {
      if (e.key !== 'Escape' || document.querySelector('.modal.show')) return;
      setAbierto(false);
      botonRef.current?.focus();
    };
    document.addEventListener('mousedown', alTocar);
    document.addEventListener('keydown', alTeclear);
    return () => {
      document.removeEventListener('mousedown', alTocar);
      document.removeEventListener('keydown', alTeclear);
      // Al desconectar, el menú desaparece con el foco adentro: sigue en la tarjeta, que pasa al costado.
      const titulo = document.getElementById('cal-google-titulo');
      if (document.activeElement === document.body && !titulo?.closest('.cal-google-pop')) titulo?.focus();
    };
  }, [abierto]);

  return (
    <div ref={menuRef}>
      <button ref={botonRef} type="button" className="cal-mas" aria-expanded={abierto}
        aria-label={`Opciones de Google Calendar${conError ? ': no se pudieron cargar tus eventos' : ''}`}
        onClick={() => setAbierto(a => !a)}>
        <i className="bi bi-three-dots-vertical" aria-hidden="true" />
        {conError && <span className="cal-mas-error" />}
      </button>
      {/* Oculta y no desmontada: si se cierra mientras guarda, el resultado no se pierde. */}
      <div className="cal-google-pop" style={{ visibility: abierto ? 'visible' : 'hidden' }}>{children}</div>
    </div>
  );
}

/** Alta (sin `evento`) o edición. Se monta de nuevo cada vez que se abre el panel. */
function Formulario({ evento, fecha: fechaInicial, ocupado, error, tituloRef, onGuardar, onCerrar }: {
  evento: Evento | null; fecha: string; ocupado: boolean; error: string | null;
  tituloRef: RefObject<HTMLInputElement | null>; onGuardar: (datos: EventoDatos) => void; onCerrar: () => void;
}) {
  const [titulo, setTitulo] = useState(evento?.titulo ?? '');
  const [fecha, setFecha] = useState(fechaInicial);
  const [hora, setHora] = useState(evento ? evento.hora ?? '' : '08:00');
  const [todoElDia, setTodoElDia] = useState(!!evento && !evento.hora);
  const [tipo, setTipo] = useState<TipoEvento | ''>(evento?.tipo ?? '');
  const [lugar, setLugar] = useState(evento?.lugar ?? '');
  const [descripcion, setDescripcion] = useState(evento?.descripcion ?? '');
  const [incompleto, setIncompleto] = useState(false);

  const enviar = (ev: FormEvent) => {
    ev.preventDefault();
    if (!titulo.trim() || !fecha || !tipo) { setIncompleto(true); return; }
    setIncompleto(false);
    onGuardar({
      titulo: titulo.trim(), fecha, hora: todoElDia ? null : hora || null, tipo,
      lugar: lugar.trim() || null, descripcion: descripcion.trim() || null,
    });
  };

  return (
    // Sin noValidate ni required: lo que falta lo dice el mensaje de abajo; una hora a medio escribir (que si no
    // se guardaría como "todo el día") o un año imposible los frena el navegador.
    <form className="cal-form" onSubmit={enviar}>
      <div className="cal-form-head">
        <button type="button" className="cal-cerrar" aria-label="Cerrar" onClick={onCerrar}>
          <i className="bi bi-x-lg" aria-hidden="true" />
        </button>
        <h2 id="cal-form-titulo">{evento ? 'Editar evento' : 'Nuevo evento'}</h2>
      </div>
      <div className="cal-form-cuerpo">
        <Form.Group controlId="cal-titulo">
          <Form.Label>Título</Form.Label>
          <Form.Control ref={tituloRef} value={titulo} onChange={e => setTitulo(e.target.value)} maxLength={120}
            aria-required placeholder="Ej.: Vacunación del rodeo" />
        </Form.Group>
        <div className="cal-form-fila">
          <CampoFecha fecha={fecha} onCambio={setFecha} />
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
        <Form.Group controlId="cal-descripcion">
          <Form.Label>Descripción (opcional)</Form.Label>
          <Form.Control as="textarea" rows={4} value={descripcion} onChange={e => setDescripcion(e.target.value)}
            maxLength={1000} placeholder="Ej.: Llevar las vacunas y avisar al veterinario" />
        </Form.Group>
      </div>
      {(incompleto || error) && (
        <p role="alert" className="cal-form-error">
          <i className="bi bi-exclamation-triangle" aria-hidden="true" />
          {incompleto ? 'Completá el título, la fecha y el tipo.' : error}
        </p>
      )}
      <div className="cal-form-pie">
        <button type="submit" className="cal-form-guardar" disabled={ocupado}>
          <i className="bi bi-check2" aria-hidden="true" /> {evento ? 'Guardar cambios' : 'Crear y compartir'}
        </button>
        <button type="button" disabled={ocupado} onClick={onCerrar}>Cancelar</button>
      </div>
    </form>
  );
}
