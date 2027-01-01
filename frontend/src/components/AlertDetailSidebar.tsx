import { useState, useEffect, useId, useRef } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { Button, Spinner } from 'react-bootstrap';
import type { AlertaResponse, AlertaDetalleResponse, AnimalAislado, SeveridadNivel, DetalleGeoespacial } from '../api/alertaApi';
import { updateAlertaEstado, getAlertaDetalle, esAnestro, esAislamiento, estadoAislado, identificadorAnimal } from '../api/alertaApi';
import { formatFecha, formatFechaLocal, formatHora, formatMinutos } from '../utils/fechas';
import { mensajeDeError } from '../utils/errores';
import { showAviso, showConfirm, type AccionAviso } from '../store/dialogStore';
import { SEVERIDAD } from '../utils/severidadColores';
import SanitarioAlertDetail from './SanitarioAlertDetail';
import SeveridadBadge from './ui/SeveridadBadge';
import DiagnosticoSection from './DiagnosticoSection';
import { useAuthStore } from '../store/authStore';
import { useEstablecimientoStore } from '../store/establecimientoStore';
import { useVentanaInseminacion, formatCountdown } from '../hooks/useVentanaInseminacion';
import { opcionesSalida, preguntarSiHayTexto, usePanelLateral } from '../hooks/usePanelLateral';
import { AVISO_CAMPERO_SALUD } from '../utils/colaAtencion';
import { ESTADO_REPRODUCTIVO_LABEL } from '../api/animalesApi';
import { formatUltimaSenial } from '../utils/caravanaTelemetria';

interface AlertDetailSidebarProps {
  alerta: AlertaResponse;
  /** Nombre del animal, si la pantalla ya lo sabe: se muestra mientras carga el detalle o si falla. */
  alias?: string | null;
  onClose: () => void;
  onActionComplete: (alertaId: number, nuevoEstado: 'CONFIRMADA' | 'DESCARTADA') => void;
  /** 'absolute' (default) positions relative to nearest positioned ancestor (MapPage).
   *  'fixed' positions relative to the viewport — use this when rendering from AnimalesPage. */
  mode?: 'absolute' | 'fixed';
  onOpenIntervencion?: () => void;
  /** Se ofrece después de resolver la alerta, para seguir sin volver a la lista. */
  siguiente?: AccionAviso;
}

const AISLADOS_VISIBLES = 3;

/** Cada alerta estrena su panel: la nota, el error y el foco de una no pasan a la siguiente. */
export default function AlertDetailSidebar(props: AlertDetailSidebarProps) {
  return <Panel key={props.alerta.id} {...props} />;
}

function Panel({ alerta, alias, onClose, onActionComplete, mode = 'absolute', onOpenIntervencion, siguiente }: AlertDetailSidebarProps) {
  const [isClosing, setIsClosing] = useState(false);
  const tituloId = useId();
  const panelRef = useRef<HTMLDivElement>(null);
  const montado = useRef(true);
  // Botón que se está guardando: lleva el spinner; los demás quedan deshabilitados con su texto.
  const [guardando, setGuardando] = useState<'descartar' | 'confirmar' | 'inseminar' | null>(null);
  const [notas, setNotas] = useState('');
  // H0010: error al confirmar/descartar; conflicto = otro usuario ya la procesó (409)
  const [actionError, setActionError] = useState<{ mensaje: string; conflicto: boolean } | null>(null);
  // Estado real tras un 409: se informa al padre al cerrar, para que el aviso no desaparezca antes de leerlo
  const estadoPorSincronizar = useRef<'CONFIRMADA' | 'DESCARTADA' | null>(null);

  const [detalle, setDetalle] = useState<AlertaDetalleResponse | null>(null);
  const [loadingDetail, setLoadingDetail] = useState(true);
  const [errorDetail, setErrorDetail] = useState<string | null>(null);
  const [intento, setIntento] = useState(0);

  const { rol } = useAuthStore();
  const { selectedId } = useEstablecimientoStore();
  const navigate = useNavigate();
  const { pathname } = useLocation();
  const [verTodosAislados, setVerTodosAislados] = useState(false);

  // Ventana optima de inseminacion con countdown en tiempo real.
  // El backend puede devolver 'CELO', 'Celo Detectado' o 'reproductivo'
  // segun venga del listado general o del endpoint especifico de celo.
  const tipoNorm = (alerta.tipo ?? '').toLowerCase();
  // El anestro llega con disparador CELO pero no tiene ventana: sin countdown ni archivado automático.
  const isAnestro = esAnestro(alerta);
  const isCelo = (tipoNorm === 'celo' || tipoNorm === 'reproductivo' || tipoNorm.includes('celo')) && !isAnestro;
  const { ventana, segundosRestantes, loading: loadingVentana, error: errorVentana, reintentar: reintentarVentana } = useVentanaInseminacion(
    isCelo ? alerta.id : null,
    selectedId ?? null,
    isCelo,
  );

  // Detección del tipo geoespacial
  const disparadorNorm = (alerta.tipo ?? '').toUpperCase();
  const isGeoespacial = disparadorNorm.includes('FUERA') || disparadorNorm.includes('PERIMETRO') ||
    (detalle?.datoDisparador ?? '').toString().toUpperCase() === 'FUERA_DE_PERIMETRO';
  const detGeo: DetalleGeoespacial | null = detalle?.detalleGeoespacial ?? null;

  // Aislamiento social: uno o más animales lejos del rodeo. Al abrir manda la lista del detalle (la más fresca);
  // si después llega la misma alerta por SSE (un animal se suma o vuelve), manda esa. Primero los que siguen afuera.
  const isAislamiento = esAislamiento(alerta);
  const detAisl = detalle?.detalleAislamiento ?? null;
  const [aisladosSse, setAisladosSse] = useState<AnimalAislado[] | null>(null);
  const [alertaPrevia, setAlertaPrevia] = useState(alerta);
  if (alerta !== alertaPrevia) {
    setAlertaPrevia(alerta);
    setAisladosSse(alerta.id === alertaPrevia.id ? alerta.animalesAislados ?? null : null);
  }
  const aislados = [...(aisladosSse ?? detAisl?.animalesAislados ?? alerta.animalesAislados ?? [])]
    .sort((a, b) => Number(!!a.tsRegreso) - Number(!!b.tsRegreso) || b.minutosFueraSeguidos - a.minutosFueraSeguidos);
  const ventanaHoras = detAisl?.ventanaHoras ?? 24;
  const tituloAislamiento = aislados.length > 1
    ? `${aislados.length} animales aislados del rodeo`
    : `#${aislados[0]?.identificador ?? identificadorAnimal(alerta)} aislado del rodeo`;

  // Contador en vivo del tiempo fuera del perímetro (tick cada segundo)
  const [segundosVivoFuera, setSegundosVivoFuera] = useState<number>(0);
  const timerRef = useRef<ReturnType<typeof setInterval> | null>(null);
  
  // Add derived estadoVisual early so the useEffect can use it
  /** El formulario de diagnóstico aparece más abajo: recibe el foco, que lo trae a la vista. */
  const [recienConfirmada, setRecienConfirmada] = useState(false);
  const estadoVisual = detalle ? detalle.estadoActual : alerta.estado;

  useEffect(() => {
    if (!isGeoespacial) return;
    
    if (estadoVisual !== 'PENDIENTE') {
      setSegundosVivoFuera(detGeo?.segundosFuera ?? 0);
      return;
    }

    // tsGeneracion llega en hora local sin offset, igual que en AlertNotificationCard y el popup del mapa
    const secondsSinceStart = Math.floor((Date.now() - new Date(alerta.tsGeneracion).getTime()) / 1000);

    setSegundosVivoFuera(Math.max(0, secondsSinceStart));
    timerRef.current = setInterval(() => setSegundosVivoFuera(s => s + 1), 1000);
    return () => { if (timerRef.current) clearInterval(timerRef.current); };
  }, [isGeoespacial, detGeo?.segundosFuera, alerta.tsGeneracion, estadoVisual]);

  useEffect(() => {
    let isMounted = true;
    if (!selectedId) return;

    const fetchDetalle = async () => {
      setLoadingDetail(true);
      setErrorDetail(null);
      try {
        const data = await getAlertaDetalle(alerta.id, selectedId);
        if (isMounted) setDetalle(data);
      } catch (err) {
        console.error("Error fetching alerta detalle:", err);
        if (isMounted) setErrorDetail(mensajeDeError(err, "Ocurrió un error al cargar el detalle de la alerta."));
      } finally {
        if (isMounted) setLoadingDetail(false);
      }
    };
    fetchDetalle();

    return () => {
      isMounted = false;
    };
  }, [alerta.id, selectedId, intento]);

  useEffect(() => {
    montado.current = true;
    return () => { montado.current = false; };
  }, []);

  const handleClose = () => {
    if (estadoPorSincronizar.current) {
      onActionComplete(alerta.id, estadoPorSincronizar.current);
      estadoPorSincronizar.current = null;
    }
    setIsClosing(true);
    setTimeout(() => {
      // Si mientras tanto se abrió otra alerta, este panel ya no está: no hay que cerrar el nuevo.
      if (montado.current) onClose();
    }, 280);
  };

  // La nota y el diagnóstico sin guardar se pierden al salir; mientras se guarda ya están en camino.
  const puedeSalir = async () => !!guardando || await preguntarSiHayTexto(panelRef.current);
  const cerrar = async () => { if (await puedeSalir()) handleClose(); };
  const irA = async (ruta: string) => {
    if (!await puedeSalir()) return;
    handleClose();
    navigate(ruta, opcionesSalida());
  };

  const alTeclear = usePanelLateral(panelRef, cerrar, isClosing);

  const descartar = async () => {
    if (guardando) return;
    const seguro = await showConfirm(`¿Descartar la alerta de ${isAislamiento ? tituloAislamiento : animalName}? No se puede deshacer.`, {
      title: 'Descartar alerta', confirmText: 'Descartar', danger: true,
    });
    if (seguro) handleAccion('DESCARTADA', false);
  };

  const handleAccion = async (nuevoEstado: 'CONFIRMADA' | 'DESCARTADA', triggerIntervencion: boolean = true) => {
    if (guardando) return;
    setGuardando(nuevoEstado === 'DESCARTADA' ? 'descartar' : triggerIntervencion ? 'inseminar' : 'confirmar');
    setActionError(null);
    try {
      await updateAlertaEstado(alerta.id, nuevoEstado, notas.trim() || undefined);

      onActionComplete(alerta.id, nuevoEstado);
      const accion = nuevoEstado === 'CONFIRMADA' ? 'confirmad' : 'descartad';
      // Si falta cargar la inseminación o el diagnóstico, todavía no se pasa a la siguiente.
      const sigueAca = nuevoEstado === 'CONFIRMADA' && (triggerIntervencion || (isSanitaria && rol === 'VETERINARIO'));
      // El formulario de inseminación que se abre ya dice que el celo quedó confirmado: el aviso taparía su título.
      if (!(triggerIntervencion && nuevoEstado === 'CONFIRMADA' && onOpenIntervencion)) showAviso(
        isCelo ? `Celo de ${animalName} ${accion}o` : `Alerta de ${isAislamiento ? tituloAislamiento : animalName} ${accion}a${sigueAca ? '. Cargá el diagnóstico.' : ''}`,
        sigueAca ? undefined : siguiente,
      );
      // Confirmar una alerta sanitaria deja el sidebar abierto para que el veterinario cargue el diagnóstico.
      if (isSanitaria && sigueAca) {
        setDetalle(d => d && { ...d, estadoActual: nuevoEstado });
        setRecienConfirmada(true);
        setGuardando(null);
        return;
      }
      if (nuevoEstado === 'CONFIRMADA' && triggerIntervencion) {
        onOpenIntervencion?.();
      }
      handleClose();
    } catch (err) {
      console.error('Error actualizando alerta:', err);
      const status = (err as { response?: { status?: number } })?.response?.status;

      if (status === 409) {
        setActionError({ mensaje: mensajeDeError(err, 'Esta alerta ya fue procesada por otro usuario.'), conflicto: true });
        // Refrescamos el detalle para mostrar el estado real y ocultar los botones
        if (selectedId) {
          try {
            const actualizado = await getAlertaDetalle(alerta.id, selectedId);
            setDetalle(actualizado);
            if (actualizado.estadoActual === 'CONFIRMADA' || actualizado.estadoActual === 'DESCARTADA') {
              estadoPorSincronizar.current = actualizado.estadoActual;
            }
          } catch (refreshErr) {
            console.error('Error refrescando alerta:', refreshErr);
          }
        }
      } else {
        setActionError({ mensaje: mensajeDeError(err, 'No se pudo actualizar la alerta. Intentá de nuevo.') + (notas.trim() ? ' Tu nota sigue acá.' : ''), conflicto: false });
      }
      setGuardando(null);
    }
  };

  let date = new Date();
  let detectedText = 'Fecha desconocida';
  let windowStart = new Date();
  let windowEnd = new Date();
  
  const caravanaText = detalle?.animalCaravanaOficial || identificadorAnimal(alerta);
  const nombre = detalle?.animalAlias || alias || alerta.animalAlias;
  const animalName = nombre || `#${caravanaText}`;
  // Link a la ficha, salvo que el panel ya esté abierto dentro de la ficha de este animal
  const fichaAnimal = `/animales/${alerta.animalId}`;
  const enFichaDelAnimal = pathname === fichaAnimal || pathname.startsWith(`${fichaAnimal}/`);

  const disparador = (detalle?.datoDisparador ?? alerta.tipo ?? '').toUpperCase();
  const isSanitaria = disparador.includes('SALUD') || disparador.includes('SANITARI');
  // El campero actúa sobre alertas de celo y geoespaciales, pero no sobre las sanitarias.
  const canActOnAlerts = rol === 'VETERINARIO' || rol === 'PRODUCTOR' || (rol === 'CAMPERO' && !isSanitaria);
  const detSan = detalle?.detalleSanitario ?? null;
  const urgente = ventana?.estado === 'ACTIVA' && ventana.proximaAVencer;
  const tono = ventana?.estado === 'ACTIVA' ? SEVERIDAD[urgente ? 'ALTA' : 'BAJA']
    : ventana?.estado === 'FUTURA' ? { ...SEVERIDAD.PERIMETRO, fg: '#1E3A5F' }
      : { bar: '#64748B', bg: '#F1F5F9', fg: '#475569' };
  const sevHeader: SeveridadNivel | null =
    (isSanitaria ? detSan?.severidad : null) ?? (alerta.severidad as SeveridadNivel | undefined) ?? null;

  try {
    const ts = detalle ? detalle.tsGeneracion : alerta.tsGeneracion;
    if (ts) {
      date = new Date(ts);
      if (isNaN(date.getTime())) throw new Error("Invalid date");
    }
    detectedText = `Detectado el ${formatFecha(date.getTime())} a las ${formatHora(date.getTime())}`;

    if (detalle && detalle.ventanaInicioIns && detalle.ventanaFinIns) {
      windowStart = new Date(detalle.ventanaInicioIns);
      windowEnd = new Date(detalle.ventanaFinIns);
    } else {
      // Sin fechas guardadas vale la ventana por defecto, la misma del contador (VentanaInseminacionCalculadora).
      windowStart = new Date(date.getTime() + 6 * 3600e3);
      windowEnd = new Date(date.getTime() + 24 * 3600e3);
    }
  } catch (e) {
    console.error("Error parsing date:", e, alerta?.tsGeneracion);
  }

  const formatHour = (d: Date) => isNaN(d.getTime()) ? '--:--' : formatHora(d.getTime());
  const formatDateOnly = (d: Date) => formatFecha(d.getTime());

  // La ventana ocupa del 20 al 80 % de la barra. El "ahora" sale del contador, que sigue la hora del backend.
  const inicioPerc = 20;
  const finPerc = 80;
  const duracionVentana = (windowEnd.getTime() - windowStart.getTime()) / 1000;
  const segundosDesdeInicio = ventana?.estado === 'ACTIVA' ? duracionVentana - segundosRestantes
    : ventana?.estado === 'FUTURA' ? -segundosRestantes : null;
  const ahoraPerc = segundosDesdeInicio !== null && duracionVentana > 0
    ? Math.min(100, Math.max(0, inicioPerc + (segundosDesdeInicio / duracionVentana) * (finPerc - inicioPerc))) : null;

  const textoAccionRecomendada = (detalle: AlertaDetalleResponse | null) => {
    if (detalle?.accionRecomendada) {
      return detalle.accionRecomendada;
    } else if (isSanitaria) {
      return 'Revisar al animal y realizar seguimiento clínico.';
    } else if (isAislamiento) {
      return 'Recorrer la zona y verificar el estado de los animales alejados del rodeo.';
    } else if (isGeoespacial) {
      return 'Verificar ubicación del animal en el mapa y retornarlo al perímetro autorizado.';
    } else if (isAnestro) {
      return 'Revisión veterinaria: el animal no registra celo en el período configurado.';
    } else if (isCelo) {
      return 'Realizar inseminación artificial dentro de la ventana óptima.';
    } else {
      return 'Revisar al animal y realizar seguimiento.';
    }
  }

  const icono = (accion: typeof guardando, clase: string) => guardando === accion
    ? <Spinner size="sm" className="me-1" aria-hidden />
    : <i className={`bi ${clase} me-1`} aria-hidden></i>;

  /** '2 h 5 min 9 s', '5 min 9 s' o '9 s'. */
  const formatTiempoFuera = (seg: number) => {
    const h = Math.floor(seg / 3600);
    const m = Math.floor((seg % 3600) / 60);
    const s = seg % 60;
    if (h > 0) return `${h} h ${m} min ${s} s`;
    if (m > 0) return `${m} min ${s} s`;
    return `${s} s`;
  };

  return (
    <>
    {mode === 'fixed' && <div className={`panel-lateral-fondo${isClosing ? ' cerrando' : ''}`} onMouseDown={(e) => e.preventDefault()} onClick={cerrar} />}
    <div
      ref={panelRef}
      role="dialog"
      aria-modal
      aria-labelledby={tituloId}
      tabIndex={-1}
      onKeyDown={alTeclear}
      className={`panel-lateral${isClosing ? ' cerrando' : ''}`}
      style={{ position: mode, width: 'min(550px, 100vw)', zIndex: 1050 }}
    >
      {/* Header */}
      <div className="p-4 bg-white border-bottom">
        <div className="d-flex justify-content-between align-items-start mb-2">
          <button type="button" className="btn btn-link text-secondary p-0 border-0 panel-lateral-cerrar" onClick={cerrar} aria-label="Cerrar detalle">
            <i className="bi bi-x-lg fs-5" aria-hidden></i>
          </button>
        </div>

        <div className="d-flex justify-content-between align-items-center mt-2 flex-wrap gap-2">
          <div style={{ minWidth: 0 }}>
            <h2 id={tituloId} className="m-0 fw-bold text-break" style={{ color: '#1E3A5F' }}>{isAislamiento ? tituloAislamiento : animalName}</h2>
            <p className="m-0 text-muted fs-6">{isAislamiento ? detAisl?.nombreLote ?? 'Aislamiento social' : nombre && `#${caravanaText}`}</p>
            {/* Aislamiento ya linkea a cada animal desde su lista */}
            {!isAislamiento && !enFichaDelAnimal && (
              <button
                type="button"
                className="btn btn-link p-0 border-0 d-inline-flex align-items-center gap-1 panel-lateral-ficha"
                style={{ fontSize: '0.85rem', color: '#1E3A5F', textDecoration: 'none', fontWeight: 600 }}
                onClick={() => irA(fichaAnimal)}
              >
                Ver ficha del animal <i className="bi bi-arrow-right" aria-hidden></i>
              </button>
            )}
          </div>
          {sevHeader && <SeveridadBadge severidad={sevHeader} />}
        </div>

        <div className="text-muted mt-3 d-flex align-items-center gap-2" style={{ fontSize: '0.9rem' }}>
          <i className="bi bi-calendar-event"></i> {detectedText}
        </div>
      </div>

      <div className="p-4 d-flex flex-column gap-4 panel-lateral-cuerpo app-scroll">

        {loadingDetail ? (
          <div className="d-flex justify-content-center align-items-center h-100 flex-column text-muted">
            <div className="spinner-border text-primary mb-3" role="status">
              <span className="visually-hidden">Cargando...</span>
            </div>
            <p>Cargando detalles de la alerta...</p>
          </div>
        ) : errorDetail ? (
          <div className="d-flex justify-content-center align-items-center h-100 flex-column text-danger text-center px-4">
            <i className="bi bi-exclamation-triangle-fill fs-1 mb-3"></i>
            <h3 className="h5 fw-bold">Error al cargar alerta</h3>
            <p>{errorDetail}</p>
            <div className="d-flex gap-2 mt-3">
              <Button variant="vigia-outline" onClick={handleClose}>Cerrar</Button>
              <Button variant="vigia" onClick={() => setIntento(n => n + 1)}>Reintentar</Button>
            </div>
          </div>
        ) : (
          <>
            {/* H0008: el backend lo marca solo en alertas de celo pendientes con la caravana sin transmitir */}
            {detalle?.datoPosiblementeDesactualizado && (
              <div
                className="d-flex align-items-start gap-2 rounded-4 px-3 py-2"
                role="alert"
                style={{ backgroundColor: '#FFF8E1', border: '1px solid #F2C94C', color: '#7A5A00', fontSize: '0.9rem' }}
              >
                <i className="bi bi-wifi-off fs-5" style={{ lineHeight: 1.2 }}></i>
                <div>
                  <div className="fw-bold">Dato posiblemente desactualizado</div>
                  {detalle.caravanaUltimaSenial
                    ? <>La caravana no transmite desde hace más de {detalle.horasUmbralDatoDesactualizado ?? 2} h (última señal {formatUltimaSenial(detalle.caravanaUltimaSenial).text}).</>
                    : <>No hay transmisiones registradas de la caravana de este animal.</>}
                  {' '}Verificá el estado del animal en campo antes de inseminar.
                </div>
              </div>
            )}

            {/* Aislamiento social: tiempo fuera del grupo + animales que se alejaron */}
            {isAislamiento && (
              <div className="d-flex flex-column gap-3">
                <div className="d-flex align-items-center gap-3 rounded-4 px-4 py-3" style={{ backgroundColor: '#FDECEC' }}>
                  <i className="bi bi-clock-history fs-3" style={{ color: '#dc3545' }}></i>
                  <div>
                    <small className="d-block" style={{ color: '#5A5A5A' }}>Tiempo acumulado fuera del grupo (últimas {ventanaHoras} h)</small>
                    <span className="fw-bold" style={{ color: '#B00020', fontSize: '1.4rem' }}>
                      {aislados.length ? formatMinutos(Math.max(...aislados.map(a => a.minutosFuera))) : '—'}
                    </span>
                  </div>
                </div>
                <p className="m-0" style={{ color: '#3F3F3F', fontSize: '0.95rem' }}>
                  {aislados.length > 1
                    ? 'Se estima que estos animales se alejaron del rodeo. Andá a revisarlos.'
                    : `Se estima que #${aislados[0]?.identificador ?? identificadorAnimal(alerta)} se alejó del rodeo. Andá a revisarlo.`}
                </p>

                <div>
                  <h3 className="h6 fw-bold mb-2" style={{ color: '#5A5A5A', fontSize: '0.8rem', letterSpacing: '.04em' }}>
                    ANIMALES QUE SE ALEJARON
                  </h3>
                  <div className="rounded-4 overflow-hidden bg-white" style={{ boxShadow: 'inset 0 0 0 1px #E8E7E7' }}>
                    {(verTodosAislados ? aislados : aislados.slice(0, AISLADOS_VISIBLES)).map((a, i) => (
                      <button
                        key={a.animalId}
                        type="button"
                        className="aislado-row w-100 d-flex align-items-center gap-3 px-3 py-2 text-start bg-transparent border-0"
                        style={{ borderTop: i ? '1px solid #E8E7E7' : 'none', opacity: a.tsRegreso ? 0.7 : 1 }}
                        title={`Abrir ficha de #${a.identificador}`}
                        onClick={() => irA(`/animales/${a.animalId}?tab=actividad`)}
                      >
                        <span style={{ width: 10, height: 10, borderRadius: '50%', flexShrink: 0, backgroundColor: SEVERIDAD[a.severidad].fg }} />
                        <span className="flex-grow-1" style={{ minWidth: 0 }}>
                          <span className="d-block fw-semibold" style={{ color: '#1E3A5F' }}>
                            #{a.identificador}
                            {estadoAislado(a) === 'VOLVIO' && (
                              <span className="badge rounded-pill ms-2" style={{ backgroundColor: '#E6F4EA', color: '#2E7D32', fontWeight: 600 }}>
                                Volvió {formatHora(new Date(a.tsRegreso!).getTime())}
                              </span>
                            )}
                            {estadoAislado(a) === 'SIN_DATOS' && (
                              <span className="badge rounded-pill ms-2" style={{ backgroundColor: '#EDF2F7', color: '#4A5568', fontWeight: 600 }}
                                title="La caravana dejó de transmitir: no se sabe si volvió al grupo.">
                                Sin datos desde {formatHora(new Date(a.tsRegreso!).getTime())}
                              </span>
                            )}
                          </span>
                          <small className="d-block text-muted text-truncate">{a.alias ?? 'Sin alias'}</small>
                        </span>
                        <span className="text-end text-nowrap">
                          <span className="d-block fw-semibold" style={{ color: '#263238', fontSize: '0.9rem' }}>{estadoAislado(a) === 'VOLVIO' ? `Estuvo fuera ${formatMinutos(a.minutosFueraSeguidos)}` : formatMinutos(a.minutosFueraSeguidos)}</span>
                          <small className="d-block text-muted">{formatMinutos(a.minutosFuera)} en {ventanaHoras} h</small>
                          <small className="d-block text-muted">{a.distanciaGrupoM != null ? `a ${a.distanciaGrupoM} m del grupo` : 'distancia sin datos'}</small>
                        </span>
                        <i className="bi bi-chevron-right" style={{ color: '#98A2B3' }}></i>
                      </button>
                    ))}
                    {aislados.length > AISLADOS_VISIBLES && (
                      <button
                        type="button"
                        className="aislado-row w-100 border-0 bg-transparent py-2 fw-medium"
                        style={{ borderTop: '1px solid #E8E7E7', color: '#1E3A5F', fontSize: '0.9rem' }}
                        onClick={() => setVerTodosAislados(v => !v)}
                      >
                        {verTodosAislados ? 'Ver menos' : `Ver ${aislados.length - AISLADOS_VISIBLES} más`}
                      </button>
                    )}
                  </div>
                </div>
              </div>
            )}

            {/* Ventana de inseminacion (solo reproductivo, no sanitario, no geoespacial) */}
            {isCelo && (
              <div>
                <h3 className="h6 fw-bold mb-3 d-flex align-items-center gap-2" style={{ color: '#1E3A5F' }}>
                  Ventana de inseminación
                </h3>

                {/* Countdown en tiempo real */}
                {(ventana || loadingVentana || errorVentana) && (
                  <div className="card border-0 rounded-4" style={{ backgroundColor: tono.bg, color: tono.fg }}>
                    <div className="card-body py-3 px-4 d-flex align-items-center justify-content-between gap-3">
                      {!ventana ? (loadingVentana ? (
                        <div className="d-flex align-items-center gap-2">
                          <Spinner size="sm" aria-hidden />
                          <small>Calculando tiempo restante...</small>
                        </div>
                      ) : (
                        <>
                          <span role="alert">No pudimos calcular el tiempo restante.</span>
                          <Button variant="vigia-outline" size="sm" onClick={reintentarVentana}>Reintentar</Button>
                        </>
                      )) : (
                        <>
                          <div className="d-flex align-items-center gap-3">
                            <i className={`bi ${urgente ? 'bi-exclamation-triangle-fill' : ventana.estado === 'ACTIVA' ? 'bi-hourglass-split' : 'bi-clock-history'} fs-3`} aria-hidden></i>
                            {ventana.estado === 'VENCIDA' ? (
                              <div>
                                <div className="fw-bold">Ventana vencida</div>
                                <small>La oportunidad de inseminación ha expirado</small>
                              </div>
                            ) : (
                              <div>
                                <div className="fw-bold font-monospace" style={{ fontSize: '1.5rem', letterSpacing: '0.05em' }}>
                                  {formatCountdown(segundosRestantes)}
                                </div>
                                <small>
                                  {ventana.estado === 'FUTURA' ? 'Tiempo hasta inicio de ventana óptima'
                                    : urgente ? `Menos de ${ventana.horasPorVencer} horas — actuar con urgencia`
                                      : 'Tiempo restante en ventana óptima'}
                                </small>
                              </div>
                            )}
                          </div>
                          {ventana.estado === 'ACTIVA' && (
                            <div className="text-end" style={{ minWidth: '80px' }}>
                              <div className="rounded-pill overflow-hidden mb-1" style={{ height: '6px', backgroundColor: '#FFFFFF' }}>
                                <div
                                  style={{
                                    height: '100%',
                                    width: `${Math.min(100, ventana.porcentajeTranscurrido)}%`,
                                    backgroundColor: tono.fg,
                                  }}
                                />
                              </div>
                              <small style={{ fontSize: '0.75rem' }}>{Math.round(ventana.porcentajeTranscurrido)}% transcurrido</small>
                            </div>
                          )}
                        </>
                      )}
                    </div>
                  </div>
                )}

                {/* Barra de horarios inicio-fin */}
                <div className="card border-0 shadow-sm rounded-4 mt-3">
                  <div className="card-body d-flex justify-content-between align-items-center">
                    <div className="text-center">
                      <div className="h4 m-0 fw-bold">{formatHour(windowStart)}</div>
                      <small className="text-muted">{formatDateOnly(windowStart)}</small>
                    </div>

                    <div className="flex-grow-1 mx-3 position-relative panel-lateral-barra">
                      <div style={{ top: 2, height: 4, width: '100%', backgroundColor: '#E0E0E0' }}></div>
                      <div style={{ top: 0, height: 8, left: `${inicioPerc}%`, width: `${finPerc - inicioPerc}%`, backgroundColor: tono.bar, borderRadius: 4 }}></div>
                      {ahoraPerc !== null && (
                        <div className="panel-lateral-ahora" style={{ left: `${ahoraPerc}%` }}>Ahora</div>
                      )}
                    </div>

                    <div className="text-center">
                      <div className="h4 m-0 fw-bold">{formatHour(windowEnd)}</div>
                      <small className="text-muted">{formatDateOnly(windowEnd)}</small>
                    </div>
                  </div>
                </div>
              </div>
            )}

            {/* Dato de origen — misma seccion para cualquier tipo de alerta */}
            <div>
              <h3 className="h6 fw-bold mb-3 d-flex align-items-center gap-2" style={{ color: '#1E3A5F' }}>
                Dato de origen
              </h3>
              <div className="card border-0 shadow-sm rounded-4">
                <div className="card-body">
                  <p className="m-0" style={{ color: '#2D3748', fontSize: '0.95rem' }}>
                    {detalle?.descripcionDatoOrigen ||
                      'El sistema detectó un comportamiento que se aparta de lo habitual para este animal.'}
                  </p>
                </div>
              </div>
            </div>

            <div>
              <h3 className="h6 fw-bold mb-3 d-flex align-items-center gap-2" style={{ color: '#1E3A5F' }}>
                Acción recomendada
              </h3>
              <div className="card border-0 shadow-sm rounded-4">
                <div className="card-body">
                  <p className="m-0" style={{ color: '#2D3748', fontSize: '0.95rem' }}>
                    {textoAccionRecomendada(detalle)}
                  </p>
                </div>
              </div>
            </div>

            {/* Detalle sanitario (solo alertas de SALUD) */}
            {isSanitaria && detSan && <SanitarioAlertDetail detalle={detSan} />}

            {/* Diagnóstico veterinario + historial clínico (solo alertas de SALUD) */}
            {isSanitaria && (
              <DiagnosticoSection
                alertaId={alerta.id}
                animalId={detalle?.animalId ?? alerta.animalId}
                showForm={rol === 'VETERINARIO' && estadoVisual === 'CONFIRMADA'}
                enfocar={recienConfirmada}
                onRegistrado={() => showAviso(`Diagnóstico de ${animalName} registrado`, siguiente)}
              />
            )}

            {/* Detalle geoespacial (solo alertas FUERA_DE_PERIMETRO) */}
            {isGeoespacial && (
              <div>
                <h3 className="h6 fw-bold mb-3 d-flex align-items-center gap-2" style={{ color: '#1E3A5F' }}>
                  <i className="bi bi-geo-alt-fill" style={{ color: '#dc3545' }}></i> Detalle de salida del perímetro
                </h3>

                {/* Contador vivo */}
                <div
                  className="card border-0 shadow-sm rounded-4 mb-3"
                  style={{ backgroundColor: SEVERIDAD.ALTA.bg }}
                >
                  <div className="card-body py-3 px-4 d-flex align-items-center gap-3">
                    <i className="bi bi-clock-history fs-3" style={{ color: SEVERIDAD.ALTA.fg }}></i>
                    <div>
                      <div
                        className="fw-bold font-monospace"
                        style={{ fontSize: '1.6rem', color: '#B00020', letterSpacing: '0.05em' }}
                      >
                        {formatTiempoFuera(segundosVivoFuera)}
                      </div>
                      <small style={{ color: '#9B1C1C' }}>Tiempo fuera del perímetro</small>
                    </div>
                  </div>
                </div>

                {/* Info grid: hora salida, lote, coordenadas */}
                <div className="card border-0 shadow-sm rounded-4">
                  <div className="card-body">
                    <div className="row g-3">

                      {/* Hora de salida */}
                      <div className="col-6">
                        <small className="text-muted d-block mb-1"><i className="bi bi-alarm me-1"></i>Hora de salida</small>
                        <span className="fw-semibold" style={{ color: '#1E3A5F' }}>
                          {formatHour(date)}
                        </span>
                        <small className="text-muted d-block" style={{ fontSize: '0.75rem' }}>
                          {formatDateOnly(date)}
                        </small>
                      </div>

                      {/* Lote */}
                      <div className="col-6">
                        <small className="text-muted d-block mb-1"><i className="bi bi-layers me-1"></i>Lote / Rodeo</small>
                        <span className="fw-semibold" style={{ color: '#1E3A5F' }}>
                          {detGeo?.nombreLote ?? 'Sin lote'}
                        </span>
                      </div>

                      {/* Última posición conocida */}
                      {detGeo?.latitud != null && detGeo?.longitud != null && (
                        <div className="col-12">
                          <small className="text-muted d-block mb-1"><i className="bi bi-crosshair me-1"></i>Última posición conocida</small>
                          <a
                            href={`https://www.google.com/maps?q=${detGeo.latitud},${detGeo.longitud}`}
                            target="_blank"
                            rel="noopener noreferrer"
                            className="fw-semibold text-danger text-decoration-none d-flex align-items-center gap-1"
                            style={{ fontSize: '0.88rem' }}
                          >
                            <i className="bi bi-map-fill"></i>
                            {detGeo.latitud.toFixed(5)}, {detGeo.longitud.toFixed(5)}
                            <i className="bi bi-box-arrow-up-right ms-1" style={{ fontSize: '0.75rem' }}></i>
                          </a>
                          <small className="text-muted d-block mt-1" style={{ fontSize: '0.75rem' }}>Ver en Google Maps</small>
                        </div>
                      )}

                      {/* Alertas antiguas sin coordenadas persistidas */}
                      {(detGeo == null || detGeo.latitud == null) && (
                        <div className="col-12">
                          <small className="text-muted d-block mb-1"><i className="bi bi-geo me-1"></i>Última posición conocida</small>
                          <span className="text-muted fst-italic" style={{ fontSize: '0.85rem' }}>No disponible para esta alerta</span>
                        </div>
                      )}

                      {pathname !== '/mapa' && (
                        <div className="col-12">
                          <Link
                            className="btn btn-sm btn-vigia-outline panel-lateral-btn"
                            to={`/mapa?animal=${alerta.animalId}`}
                            onClick={(e) => { e.preventDefault(); irA(`/mapa?animal=${alerta.animalId}`); }}
                          >
                            <i className="bi bi-geo-alt me-1" aria-hidden></i> Ver en el mapa
                          </Link>
                        </div>
                      )}
                    </div>
                  </div>
                </div>
              </div>
            )}

            {/* Ultimos Estados Reproductivos (solo reproductivo, no geoespacial) */}
            {!isSanitaria && !isGeoespacial && !isAislamiento && detalle?.ultimosEstadosReproductivos && detalle.ultimosEstadosReproductivos.length > 0 && (
              <div>
                <h3 className="h6 fw-bold mb-3 d-flex align-items-center gap-2" style={{ color: '#1E3A5F' }}>
                  <i className="bi bi-activity"></i> Últimos estados reproductivos
                </h3>
                <div className="d-flex flex-column gap-2">
                  {detalle.ultimosEstadosReproductivos.map((estado, idx) => (
                    <div key={estado.id || idx} className="card border-0 shadow-sm rounded-3">
                      <div className="card-body py-2 px-3 d-flex justify-content-between align-items-center">
                        <div>
                          <span className="fw-semibold d-block" style={{ color: '#1E3A5F' }}>
                            {ESTADO_REPRODUCTIVO_LABEL[estado.estado] ?? estado.estado}
                          </span>
                          <small className="text-muted d-block" style={{ fontSize: '0.8rem' }}>
                            {estado.fechaRegistro ? formatFecha(estado.fechaRegistro) : '--'}
                            {estado.registradoPor ? ` • ${estado.registradoPor}` : ''}
                          </small>
                        </div>
                        <div className="text-end">
                          {estado.fechaUltimoParto && (
                            <small className="d-block text-muted" style={{ fontSize: '0.75rem' }}>
                              Parto: {formatFechaLocal(estado.fechaUltimoParto)}
                            </small>
                          )}
                          {estado.fechaUltimaInseminacion && (
                            <small className="d-block text-muted" style={{ fontSize: '0.75rem' }}>
                              Insem: {formatFechaLocal(estado.fechaUltimaInseminacion)}
                            </small>
                          )}
                        </div>
                      </div>
                    </div>
                  ))}
                </div>
              </div>
            )}

            {/* Notas — oculto para VETERINARIO */}
            {detalle?.nota && (
              <div>
                <h3 className="h6 fw-bold mb-3" style={{ color: '#1E3A5F' }}>
                  {estadoVisual === 'DESCARTADA' ? 'Motivo del descarte' : 'Nota'}
                </h3>
                <p className="m-0 text-break" style={{ color: '#2D3748', fontSize: '0.95rem' }}>{detalle.nota}</p>
              </div>
            )}
            {rol !== 'VETERINARIO' && canActOnAlerts && estadoVisual === 'PENDIENTE' && (
              <div>
                <label htmlFor={`${tituloId}-notas`} className="h6 fw-bold mb-3 d-block" style={{ color: '#1E3A5F' }}>
                  Notas
                </label>
                <div className="position-relative">
                  <textarea
                    id={`${tituloId}-notas`}
                    className="form-control rounded-3"
                    maxLength={200}
                    rows={3}
                    placeholder="Agregá una nota (opcional)..."
                    value={notas}
                    onChange={(e) => setNotas(e.target.value)}
                    style={{ resize: 'none', paddingRight: '15px', paddingBottom: '30px' }}
                  ></textarea>
                  <small className="text-muted position-absolute" style={{ bottom: '10px', right: '15px' }}>
                    {notas.length}/200
                  </small>
                </div>
              </div>
            )}

            {(detalle?.animalRaza || estadoVisual !== 'PENDIENTE') && (
            <div>
              <h3 className="h6 fw-bold mb-3 d-flex align-items-center gap-2" style={{ color: '#1E3A5F' }}>
                Información adicional
              </h3>
              <div className="card border-0 shadow-sm rounded-4">
                <div className="card-body d-flex flex-wrap gap-4">
                  {estadoVisual !== 'PENDIENTE' && (
                    <div>
                      <small className="text-muted d-block mb-1">Estado</small>
                      <span className="fw-semibold text-dark">{estadoVisual}</span>
                      {detalle?.usuarioAccion && <small className="d-block text-muted mt-1">por {detalle.usuarioAccion}</small>}
                    </div>
                  )}
                  {detalle?.animalRaza && (
                    <div>
                      <small className="text-muted d-block mb-1">Raza</small>
                      <span className="fw-semibold text-dark">{detalle.animalRaza}</span>
                    </div>
                  )}
                </div>
              </div>
            </div>
            )}
          </>
        )}
      </div>

      {rol === 'CAMPERO' && isSanitaria && !loadingDetail && !errorDetail && estadoVisual === 'PENDIENTE' && (
        <p className="m-0 px-4 py-3 bg-white border-top" style={{ color: '#1E3A5F' }}>
          <i className="bi bi-info-circle me-2" aria-hidden></i>{AVISO_CAMPERO_SALUD}
        </p>
      )}

      {/* H0010: aviso de error al confirmar/descartar, fijo sobre el pie para que siempre se vea */}
      {actionError && (
        <div
          className="d-flex align-items-start gap-2 px-4 py-3 border-top"
          role="alert"
          style={actionError.conflicto
            ? { backgroundColor: '#E3F2FD', color: '#0D47A1', fontSize: '0.9rem' }
            : { backgroundColor: '#FDECEA', color: '#B71C1C', fontSize: '0.9rem' }}
        >
          <i className={`bi ${actionError.conflicto ? 'bi-person-check' : 'bi-exclamation-triangle'} fs-5`} style={{ lineHeight: 1.2 }}></i>
          <div>
            {actionError.conflicto && <div className="fw-bold">Alerta ya procesada</div>}
            {actionError.mensaje}
          </div>
        </div>
      )}

      {/* Acciones — Productor y Veterinario siempre; Campero salvo en alertas sanitarias */}
      {canActOnAlerts && !loadingDetail && !errorDetail && estadoVisual === 'PENDIENTE' && (
        <div className="px-4 py-3 bg-white border-top d-flex flex-column gap-2 panel-lateral-pie">
          <p className="m-0" style={{ color: '#475569', fontSize: '0.875rem' }}>
            Confirmar o descartar es definitivo: no se puede deshacer.
          </p>
          <div className="d-flex gap-3 justify-content-between">
            <Button
              variant="vigia-outline"
              className="flex-grow-1 py-2"
              onClick={descartar}
              aria-disabled={!!guardando}
            >
              {icono('descartar', 'bi-x-circle')} Descartar alerta
            </Button>
            <Button
              variant={isCelo ? 'vigia-outline' : 'vigia'}
              className="flex-grow-1 py-2"
              onClick={() => handleAccion('CONFIRMADA', false)}
              aria-disabled={!!guardando}
            >
              {icono('confirmar', 'bi-check2')} {isSanitaria ? 'Confirmar alerta' : isGeoespacial ? 'Confirmar salida' : isAislamiento ? 'Confirmar aislamiento' : isCelo ? 'Confirmar celo' : isAnestro ? 'Confirmar anestro' : 'Confirmar alerta'}
            </Button>
          </div>
          {isCelo && (
            <Button
              variant="vigia"
              className="w-100 py-2"
              onClick={() => handleAccion('CONFIRMADA', true)}
              aria-disabled={!!guardando}
            >
              {icono('inseminar', 'bi-clipboard-plus')} Confirmar celo y cargar inseminación
            </Button>
          )}
        </div>
      )}

      <style>{`
        .aislado-row:hover { background-color: #F8F9FC !important; }
      `}</style>
    </div>
    </>
  );
}
