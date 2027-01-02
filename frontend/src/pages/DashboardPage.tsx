import { Fragment, useState, useEffect, useMemo, useRef, type ReactNode } from 'react';
import { Button, Spinner, Alert, OverlayTrigger, Tooltip } from 'react-bootstrap';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { useIsFetching, useQuery, useQueryClient } from '@tanstack/react-query';
import { CircleMarker, MapContainer, TileLayer, useMap } from 'react-leaflet';
import L from 'leaflet';
import 'leaflet/dist/leaflet.css';

import { getAnimales, getPesosEstablecimiento, ESTADO_REPRODUCTIVO_LABEL } from '../api/animalesApi';
import type { IntervencionResponse } from '../api/animalesApi';
import {
    calcularGananciaPeso, ADPV_PIERDE, COBERTURA_BAJA_PCT, DIAS_COBERTURA, DIAS_COMPARACION, DIAS_PESADA_VIGENTE,
} from '../utils/gananciaPeso';
import { esAnestro, updateAlertaEstado } from '../api/alertaApi';
import type { AlertaResponse } from '../api/alertaApi';
import { getRodeoLotes } from '../api/rodeoLotesApi';
import { getAnimalesMapa } from '../api/animalesApi';
import { getCentroMando, getResumenEjecutivo, getSaludReproduccion } from '../api/dashboardApi';
import { SEVERIDAD } from '../utils/severidadColores';
import type { AnimalResumen, CentroMandoResponse, ResumenEjecutivoResponse } from '../api/dashboardApi';
import type { AnimalMapa } from '../api/animalesApi';
import { useAuthStore } from '../store/authStore';
import { useEstablecimientoStore } from '../store/establecimientoStore';
import { useAlertasStream } from '../hooks/useAlertasStream';
import { useListaAnimada } from '../hooks/useListaAnimada';
import { estadoPin } from '../utils/animalPins';
import {
    describirFila, horasDesde, segundosRestantes, tiempoVentana,
} from '../utils/colaAtencion';
import { formatDiaMes, formatHora, formatMinutos, lunesDeSemanaIso } from '../utils/fechas';
import { valoresGrillaY } from '../utils/graficoTendencia';
import AlertDetailSidebar from '../components/AlertDetailSidebar';
import { showAlert, showAviso, showConfirm } from '../store/dialogStore';
import IntervencionFormPanel from '../components/IntervencionFormPanel';
import PageSpinner from '../components/ui/PageSpinner';
import EstadoBadge from '../components/ui/EstadoBadge';
import SeveridadBadge from '../components/ui/SeveridadBadge';
import SortableTh from '../components/ui/SortableTh';
import TableMessage from '../components/ui/TableMessage';
import { useSort } from '../components/ui/useSort';
import { mensajeDeError } from '../utils/errores';
import { conEsqueletoMinimo } from '../utils/esqueleto';
import DashboardEsqueleto from './DashboardEsqueleto';
import './DashboardPage.css';

// ── Helpers ──────────────────────────────────────────────────────────────────

const PERIODOS_DIAS = [7, 30, 90];  // opciones del selector de período (Salud y Por lote)
const PERIODO_DEFAULT_DIAS = 30;
const REFRESCO_SIN_VIVO_MS = 120_000; // sin conexión en vivo se pide todo de nuevo cada tanto
const ESPERA_REFRESCO_MS = 3000;    // junta las alertas que llegan en tanda en una sola actualización

// Card "Ganancia de peso"
const ADPV_AYUDA = 'Kilos por día que gana un animal entre una pesada y otra (ADPV). Es la mediana de los que tienen al menos 2 pesadas.';
const GRUPOS_PESO = [
    { key: 'gana', label: 'Gana' },
    { key: 'estable', label: 'Estable' },
    { key: 'pierde', label: 'Pierde' },
] as const;
const REVISAR_MAX = 5;              // filas por sub-sección en "Animales a revisar"
const PARTOS_MAX = 6;               // próximos días con partos, debajo del calendario anual
const CELOS_MAX = 3;                // filas de celos con ventana abierta en "Estado reproductivo del rodeo"

const AYUDA_VENTANAS_PERDIDAS = 'Celos cuya ventana cerró sin que nadie los atendiera o, ya confirmados, sin una inseminación cargada.';

/** Puntos del mapa chico, de menor a mayor urgencia: los últimos se dibujan arriba. */
const PUNTOS_MAPA = [
    { estado: 'sindatos', label: 'Sin datos recientes', color: '#64748B', radio: 5 },
    { estado: 'normal', label: 'Sin alertas', color: '#6E9410', radio: 5 },
    { estado: 'borde', label: 'Alerta media o baja', color: '#B27D00', radio: 7 },
    { estado: 'critico', label: 'Alerta alta', color: '#D50000', radio: 8 },
] as const;

const TIPO_INTERVENCION_LABEL: Record<IntervencionResponse['tipo'], string> = {
    TRATAMIENTO: 'Tratamiento',
    VACUNACION: 'Vacunación',
    REVISION_VETERINARIA: 'Revisión veterinaria',
    INSEMINACION: 'Inseminación',
    OTRO: 'Otro',
};

function nombreAnimal(a: { id: number; alias?: string | null; idCaravanaOficial?: string | null } | null | undefined): string {
    if (!a) return '—';
    return a.alias || `#${a.idCaravanaOficial || a.id}`;
}

/** Un aislamiento puede ser de varios animales: se nombra al primero y se cuenta el resto (" y 2 más"). */
function yMas(alerta: AlertaResponse): string {
    const otros = (alerta.animalesAislados?.length ?? 1) - 1;
    return otros > 0 ? ` y ${otros} más` : '';
}

// Tooltip de partos: encabezado + hasta 5 nombres
function tooltipPartos(header: string, animales: AnimalResumen[]): string {
    const MAX_SHOW = 5;
    const lineas = animales.slice(0, MAX_SHOW).map(a => `• ${nombreAnimal(a)}`);
    if (animales.length > MAX_SHOW) lineas.push(`• …y ${animales.length - MAX_SHOW} más`);
    return [header, ...lineas].join('\n');
}

/** Guarda la hora de llegada con los datos: mientras carga otro filtro se ven los anteriores, y `dataUpdatedAt` es 0. */
const conHora = async <T,>(pedido: Promise<T>) => ({ ...await pedido, recibidoEn: Date.now() });

const verAnimales = (n: number) => `Ver ${n} ${n === 1 ? 'animal' : 'animales'}`;
const TITULO_PESTANA: Record<DashTab, string> = {
    mando: 'Hoy', salud: 'Salud y reproducción', ejecutivo: 'Por lote y equipo',
};

const dias = (n: number) => `${n} ${n === 1 ? 'día' : 'días'}`;
const partosEsperados = (n: number) => `${n} ${n === 1 ? 'parto esperado' : 'partos esperados'}`;

// ── MapFitter ─────────────────────────────────────────────────────────────────
function MapFitter({ animales }: { animales: AnimalMapa[] }) {
    const map = useMap();
    useEffect(() => {
        if (animales.length === 0) return;
        const bounds = L.latLngBounds(animales.map(a => [a.latitud!, a.longitud!] as [number, number]));
        // Sin animación: si la página se cierra a mitad del zoom, Leaflet falla sobre un mapa que ya no existe.
        map.fitBounds(bounds, { padding: [20, 20], maxZoom: 14, animate: false });
    }, [animales, map]);
    return null;
}

// ── Types ─────────────────────────────────────────────────────────────────────

// ─────────────────────────────────────────────────────────────────────────────

// ── Tipos de alerta del gráfico de tendencia ─────────────────────────────
const TREND: Record<string, { label: string; color: string }> = {
    CELO: { label: 'Celo', color: '#1A3558' },
    SALUD: { label: 'Salud', color: '#6E9410' },
    FUERA_DE_PERIMETRO: { label: 'Perímetro', color: SEVERIDAD.PERIMETRO.fg },
};

// ── SVG line chart helper ─────────────────────────────────────────────
function TrendChart({ datos, semanas, tipos }: {
    datos: Record<string, number[]>;
    semanas: string[];
    tipos: string[];
}) {
    // El dibujo mide lo mismo que la card (1 unidad = 1 px): el texto de los ejes no se achica en el celular.
    const contenedor = useRef<HTMLDivElement>(null);
    const [W, setW] = useState(480);
    useEffect(() => {
        const ro = new ResizeObserver(([e]) => setW(e.contentRect.width));
        ro.observe(contenedor.current!);
        return () => ro.disconnect();
    }, []);
    const n = Math.max(semanas.length, 1);
    const H = 130; const PAD = { t: 10, b: 8, l: 84 };
    const paso = (W - PAD.l) / n;
    const maxVal = Math.max(...tipos.flatMap(t => datos[t]), 1);
    const yRange = H - PAD.t - PAD.b;

    // Cada punto cae en el centro de su columna de la tabla de abajo.
    const toX = (i: number) => PAD.l + (i + 0.5) * paso;
    const toY = (v: number) => PAD.t + yRange - (v / maxVal) * yRange;

    return (
        <div className="dash-trend" ref={contenedor}>
            {/* Los valores están en la tabla: el dibujo no le agrega nada a un lector de pantalla */}
            <svg width={W} height={H} style={{ display: 'block' }} aria-hidden>
                {valoresGrillaY(maxVal).map(v => (
                    <g key={v}>
                        <line x1={PAD.l} x2={W} y1={toY(v)} y2={toY(v)} stroke="#E2E8F0" strokeWidth={1} />
                        <text x={PAD.l - 8} y={toY(v) + 4} textAnchor="end" fontSize={12} fill="#64748B">{v}</text>
                    </g>
                ))}
                {tipos.map(tipo => (
                    <g key={tipo} fill={TREND[tipo]?.color} stroke={TREND[tipo]?.color}>
                        <polyline
                            points={datos[tipo].map((v, i) => `${toX(i)},${toY(v)}`).join(' ')}
                            fill="none" strokeWidth={2} strokeLinejoin="round" strokeLinecap="round"
                        />
                        {datos[tipo].map((v, i) => <circle key={i} cx={toX(i)} cy={toY(v)} r={3} />)}
                    </g>
                ))}
            </svg>
            <table className="dash-trend-tabla">
                <caption className="visually-hidden">Alertas por semana, según el lunes en que empieza</caption>
                <thead>
                    <tr>
                        <th scope="col" style={{ width: PAD.l }}>Semana del</th>
                        {semanas.map((s, i) => (
                            <th key={s} scope="col">
                                {/* Si no entran todas las fechas, se ve una de cada dos */}
                                <span className={paso < 38 && i % 2 ? 'visually-hidden' : undefined}>{lunesDeSemanaIso(s)}</span>
                            </th>
                        ))}
                    </tr>
                </thead>
                <tbody>
                    {tipos.map(tipo => (
                        <tr key={tipo}>
                            <th scope="row">
                                <span className="dash-dot" style={{ background: TREND[tipo]?.color }} /> {TREND[tipo]?.label ?? tipo}
                            </th>
                            {datos[tipo].map((v, i) => <td key={i}>{v}</td>)}
                        </tr>
                    ))}
                </tbody>
            </table>
        </div>
    );
}

type DashTab = 'mando' | 'ejecutivo' | 'salud';

/** Falló la carga de la pestaña. Si quedaron datos de antes, avisa de qué hora son. */
function AvisoCarga({ error, datosDe, titulo = 'No pudimos traer los datos. Probá de nuevo.', urlAlertas, reintentando, onReintentar }: {
    error: unknown;
    datosDe: number | null;
    titulo?: string;
    /** Con establecimiento elegido: adónde seguir trabajando mientras tanto. */
    urlAlertas?: string;
    reintentando: boolean;
    onReintentar: () => void;
}) {
    if (!error) return null;
    const detalle = mensajeDeError(error, '');
    return (
        <Alert variant={datosDe ? 'warning' : 'danger'} className="dash-aviso">
            <i className="bi bi-exclamation-triangle" aria-hidden />
            <div className="dash-aviso-texto">
                <strong>{datosDe ? `No se pudo actualizar. Estás viendo los datos de las ${formatHora(datosDe)}.` : titulo}</strong>
                {detalle && <div>{detalle}</div>}
                {urlAlertas && <div>Mientras tanto, podés ver las pendientes en <Link className="alert-link" to={urlAlertas}>Alertas</Link>.</div>}
            </div>
            <Button variant="vigia-outline" size="sm" className="rounded-pill px-3" onClick={() => { if (!reintentando) onReintentar(); }}>
                {reintentando && <Spinner animation="border" size="sm" className="me-1 dash-refrescar-spinner" aria-hidden />}
                Reintentar
            </Button>
        </Alert>
    );
}

// ponytail: los ids viajan en la URL; con miles de animales, recargar esa página puede pasar el límite del servidor.
// Si pasa, filtrar en el backend.
const urlAnimales = (ids: number[], motivo: string) =>
    `/animales?${new URLSearchParams({ ids: ids.join(','), motivo })}`;

/** Número (o detalle) de un indicador; con animales detrás, abre su lista. */
function Indicador({ ids, motivo, className, children }: { ids?: number[]; motivo: string; className?: string; children: ReactNode }) {
    return <Numero to={!!ids?.length && urlAnimales(ids, motivo)} titulo={`Ver animales: ${motivo}`} className={className}>{children}</Numero>;
}

function Numero({ to, titulo, className = '', children }: { to: string | false; titulo: string; className?: string; children: ReactNode }) {
    return to
        ? <Link className={`dash-indicador ${className}`} to={to} title={titulo}>{children}</Link>
        : <span className={className}>{children}</span>;
}

/** Lo que dice al final una fila que se puede tocar: una flecha lleva a otra página, "Atender" abre la alerta. */
const IrA = () => <i className="bi bi-chevron-right dash-ir" aria-hidden />;
const Atender = ({ texto = 'Atender' }: { texto?: string }) => <span className="dash-atender">{texto}</span>;

/** Card que se puede cerrar. En el celular arranca cerrada, para que lo urgente quede a mano. */
function CardPlegable({ icono, titulo, ayuda, className = '', children }: { icono: string; titulo: string; ayuda?: string; className?: string; children: ReactNode }) {
    const [abierta] = useState(() => !window.matchMedia('(max-width: 767.98px)').matches);
    return (
        <details className={`dash-card dash-plegable ${className}`} open={abierta}>
            <summary>
                <h2 className="dash-card-title"><i className={`bi ${icono}`} aria-hidden />{titulo}</h2>
                {ayuda && <Ayuda>{ayuda}</Ayuda>}
                <i className="bi bi-chevron-down dash-plegable-flecha" aria-hidden />
            </summary>
            {children}
        </details>
    );
}

/** Partos de un día o una semana, en filas: las barras y los días del calendario son chicos para tocarlos. */
function ListaPartos({ filas, onVer, verTodos }: {
    filas: { texto: string; motivo: string; animales: AnimalResumen[] }[];
    onVer: (animales: AnimalResumen[], motivo: string) => void;
    verTodos: { texto: string; motivo: string };
}) {
    return (
        <div className="dash-partos-proximos">
            {filas.slice(0, PARTOS_MAX).map(({ texto, motivo, animales }) => (
                <button key={texto} type="button" className="dash-salud-revisar-row" onClick={() => onVer(animales, motivo)}>
                    <span className="dash-salud-revisar-nombre">{texto}</span>
                    <span className="dash-salud-revisar-tiempo">{partosEsperados(animales.length)}</span>
                    <IrA />
                </button>
            ))}
            {filas.length > PARTOS_MAX && (
                <button className="dash-ver-todas-btn" onClick={() => onVer(filas.flatMap(f => f.animales), verTodos.motivo)}>{verTodos.texto}</button>
            )}
        </div>
    );
}

/** Signo de pregunta junto a un término: lo explica al pasar el mouse, tocarlo o llegar con Tab. */
function Ayuda({ children }: { children: string }) {
    return (
        <OverlayTrigger placement="top" trigger={['hover', 'focus']} overlay={<Tooltip>{children}</Tooltip>}>
            <button type="button" className="dash-ayuda" aria-label={children}>
                <i className="bi bi-question-circle" aria-hidden />
            </button>
        </OverlayTrigger>
    );
}

const ALERTAS_100_FACTOR = 1.4;  // más de 40 % sobre el promedio de los lotes
const COBERTURA_LOTE_MIN = 80;
const VACIAS_LOTE_MAX = 15;

/** Resumen por lote. Lo que se aparta de los umbrales va destacado. */
function TablaLotes({ re }: { re: ResumenEjecutivoResponse }) {
    const { ordenadas, orden } = useSort(re.rodeos);
    const columnas = {
        animales: 'Animales',
        coberturaPorcentaje: 'Caravanas funcionando',
        alertasPendientes: 'Alertas pendientes',
        alertasCada100: 'Alertas cada 100 animales',
        ventanasPerdidas: `Ventanas perdidas (${re.periodoDias} días)`,
        vaciasLargasPorcentaje: `Vacías hace más de ${re.umbrales.diasVaciaLarga} días`,
    };
    const destacado = (si: boolean, tono: 'red' | 'yellow', texto: string) =>
        si ? (
            <span className={`dash-exec-cell-badge dash-exec-badge-${tono}`}>
                <i className="bi bi-exclamation-triangle-fill" aria-hidden />
                <span className="visually-hidden">Para revisar: </span>{texto}
            </span>
        ) : texto;

    return (
        <div className="vigia-table-wrapper">
            <table className="vigia-table dash-exec-table">
                {/* En el celular es una tira que se desplaza: al llegar con Tab, el encabezado queda entero a la vista */}
                <thead onFocus={e => { if (e.target.matches(':focus-visible')) e.target.scrollIntoView({ block: 'nearest', inline: 'center' }); }}>
                    <tr>
                        <SortableTh campo="nombre" orden={orden}>Lote</SortableTh>
                        {Object.entries(columnas).map(([campo, titulo]) => (
                            <SortableTh key={campo} campo={campo} orden={orden} className="text-center">{titulo}</SortableTh>
                        ))}
                        <th className="text-center">Acciones</th>
                    </tr>
                </thead>
                <tbody>
                    {ordenadas.length === 0 && <TableMessage colSpan={8}>No hay lotes activos registrados</TableMessage>}
                    {ordenadas.map(row => (
                        <tr key={row.id}>
                            <td className="dash-exec-rodeo-name">{row.nombre}</td>
                            {/* data-label: en pantallas chicas cada lote es una tarjeta, con el encabezado junto al valor */}
                            <td data-label={columnas.animales}>{row.animales}</td>
                            <td data-label={columnas.coberturaPorcentaje}>
                                {destacado(row.coberturaPorcentaje < COBERTURA_LOTE_MIN, 'red', `${row.coberturaPorcentaje}%`)}
                            </td>
                            <td data-label={columnas.alertasPendientes}>{row.alertasPendientes}</td>
                            <td data-label={columnas.alertasCada100}>
                                {destacado(row.alertasCada100 > re.promedio.alertasCada100 * ALERTAS_100_FACTOR, 'red', `${row.alertasCada100}`)}
                            </td>
                            <td data-label={columnas.ventanasPerdidas}>{row.ventanasPerdidas}</td>
                            <td data-label={columnas.vaciasLargasPorcentaje}>
                                {destacado(row.vaciasLargasPorcentaje > VACIAS_LOTE_MAX, 'yellow', `${row.vaciasLargasPorcentaje}%`)}
                            </td>
                            <td className="text-center">
                                <Link
                                    className="btn btn-sm btn-vigia-outline dash-exec-ver-btn rounded-pill px-3"
                                    aria-label={`Ver animales de ${row.nombre}`}
                                    to={`/animales?rodeo=${row.id}`}
                                >
                                    Ver
                                </Link>
                            </td>
                        </tr>
                    ))}
                </tbody>
            </table>
        </div>
    );
}

/** Fila que lleva a la ficha del animal; si el animal ya no está, solo texto. */
function FilaAnimal({ animal, ...resto }: { animal: AnimalResumen | null; className: string; children: ReactNode }) {
    return <Fila to={animal && `/animales/${animal.id}`} {...resto} />;
}

/** Sin destino es una fila común. */
function Fila({ to, className, children }: { to: string | 0 | null; className: string; children: ReactNode }) {
    return to ? <Link className={className} to={to}>{children}<IrA /></Link> : <div className={className}>{children}</div>;
}

/** Sin animales no hay nada que vigilar: en vez de indicadores en cero, cómo empezar. */
function SinAnimales({ rol, enLote, onVerTodos }: { rol: string | null; enLote: boolean; onVerTodos: () => void }) {
    const navigate = useNavigate();
    return (
        <div className="dash-empty">
            <p className="dash-empty-titulo">
                {enLote ? 'No hay animales en este lote' : 'Todavía no hay animales en este establecimiento'}
            </p>
            {enLote ? (
                <Button variant="vigia-outline" className="rounded-pill px-3" onClick={onVerTodos}>Ver todos los lotes</Button>
            ) : (
                <>
                    <p>
                        {rol === 'PRODUCTOR'
                            ? 'Cargá los animales y vinculales una caravana para empezar a recibir alertas.'
                            : 'Cuando el productor cargue animales con caravana, acá vas a ver las alertas.'}
                    </p>
                    {rol === 'PRODUCTOR' && (
                        <Button variant="vigia" className="rounded-pill px-3" onClick={() => navigate('/animales')}>Ir a Animales</Button>
                    )}
                </>
            )}
        </div>
    );
}

export default function DashboardPage() {
    const selectedId = useEstablecimientoStore(s => s.selectedId);
    const navigate = useNavigate();

    // La pestaña vive en la URL (?tab=salud): al volver con "atrás" desde otra página se restaura.
    // `replace` para que cambiar de pestaña no agregue entradas al historial.
    const [searchParams, setSearchParams] = useSearchParams();
    const tabParam = searchParams.get('tab');
    const activeTab: DashTab = tabParam === 'salud' || tabParam === 'ejecutivo' ? tabParam : 'mando';
    // Los filtros también viven en la URL, por lo mismo. null = valor por defecto.
    const setParam = (clave: string, valor: string | null) => setSearchParams(prev => {
        if (valor === null) prev.delete(clave); else prev.set(clave, valor);
        return prev;
    }, { replace: true });
    useEffect(() => {
        document.title = `${TITULO_PESTANA[activeTab]} | VigIA`;
        return () => { document.title = 'VigIA'; };
    }, [activeTab]);
    const setActiveTab = (tab: DashTab) => setParam('tab', tab === 'mando' ? null : tab);

    const rol = useAuthStore(s => s.rol);
    const cargaEstablecimientos = useEstablecimientoStore(s => s.carga);
    const cargarEstablecimientos = useEstablecimientoStore(s => s.cargarEstablecimientos);
    const establecimiento = useEstablecimientoStore(s => s.establecimientos.find(e => e.id === s.selectedId));

    const periodoParam = Number(searchParams.get('dias'));
    const periodoDias = PERIODOS_DIAS.includes(periodoParam) ? periodoParam : PERIODO_DEFAULT_DIAS;
    const partosVista = searchParams.get('partos') === 'anio' ? 'anio' : 'semanas';

    // Alerta abierta en el panel de detalle, y la que se está interviniendo
    const [alertaAbierta, setAlertaAbierta] = useState<{ alerta: AlertaResponse; animal: AnimalResumen | null } | null>(null);
    const [intervencion, setIntervencion] = useState<typeof alertaAbierta>(null);
    const [verTodasVentanas, setVerTodasVentanas] = useState(false);
    // Alertas elegidas en la cola para resolver juntas; null = sin elegir.
    const [seleccion, setSeleccion] = useState<number[] | null>(null);
    const [resolviendo, setResolviendo] = useState(false);
    const abrirAlerta = (item: NonNullable<typeof alertaAbierta>) => {
        showAviso(null);
        setAlertaAbierta(item);
    };
    /** Con el celo ya confirmado no queda nada que decidir en el detalle: falta cargar la inseminación. */
    const atender = (item: NonNullable<typeof alertaAbierta>) => {
        if (item.alerta.estado !== 'CONFIRMADA') return abrirAlerta(item);
        showAviso(null);
        setIntervencion(item);
    };
    // "Siguiente: …" es de esta lista: no vale en otra página ni con otro establecimiento.
    useEffect(() => () => showAviso(null), [selectedId]);
    // Al cambiar de establecimiento se cierran: son de una alerta del anterior.
    const [idPrevio, setIdPrevio] = useState(selectedId);
    if (selectedId !== idPrevio) {
        setIdPrevio(selectedId);
        setAlertaAbierta(null);
        setIntervencion(null);
        setSeleccion(null);
    }

    // ── Datos ────────────────────────────────────────────────────────────────
    // La clave lleva el establecimiento y los filtros: nunca se muestran datos de otro establecimiento.
    const queryClient = useQueryClient();
    const hayEstablecimiento = !!selectedId;
    const id = selectedId ?? 0;
    const clave = (...resto: unknown[]) => ['dashboard', selectedId, ...resto];
    // Al cambiar un filtro, lo anterior queda atenuado hasta que llega lo nuevo (solo dentro del mismo establecimiento).
    const anterior = <T,>(previo: T | undefined, consulta?: { queryKey: readonly unknown[] }) =>
        consulta?.queryKey[1] === selectedId ? previo : undefined;

    const rodeosQ = useQuery({ queryKey: clave('rodeos'), queryFn: () => getRodeoLotes(id), enabled: hayEstablecimiento });
    const rodeos = useMemo(() => (rodeosQ.data ?? []).filter(r => r.activo), [rodeosQ.data]);

    const rodeosFallo = rodeosQ.isError && !rodeosQ.data;

    // El lote de la URL vale solo si es de este establecimiento. Hasta saberlo no se pide nada que dependa de él.
    const loteParam = Number(searchParams.get('lote')) || null;
    const loteListo = hayEstablecimiento && (loteParam === null || !rodeosQ.isPending);
    const loteFilter = loteParam !== null && rodeos.some(r => r.id === loteParam) ? loteParam : 'todos';
    const rodeoId = loteFilter === 'todos' ? undefined : loteFilter;
    const urlAlertas = loteFilter === 'todos' ? '/alertas' : `/alertas?lote=${loteFilter}`;
    const urlAlertasDe = (tipo: 'CELO' | 'SALUD') => `${urlAlertas}${rodeoId ? '&' : '?'}tipo=${tipo}`;
    const loteAjeno = loteParam !== null && rodeosQ.isSuccess && loteFilter === 'todos';
    useEffect(() => {
        if (loteAjeno) setSearchParams(prev => { prev.delete('lote'); return prev; }, { replace: true });
    }, [loteAjeno, setSearchParams]);

    // Una alerta nueva o procesada por otro actualiza lo que se ve. El worker las publica en tanda: se espera un poco.
    const refrescoPendiente = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);
    const refrescarPorAlerta = () => {
        if (refrescoPendiente.current) return;
        refrescoPendiente.current = setTimeout(() => {
            refrescoPendiente.current = undefined;
            queryClient.invalidateQueries({
                queryKey: ['dashboard'],
                predicate: q => !['rodeos', 'animales', 'pesos'].includes(q.queryKey[2] as string),
            });
        }, ESPERA_REFRESCO_MS);
    };
    useEffect(() => () => clearTimeout(refrescoPendiente.current), []);
    const sinVivo = useAlertasStream(selectedId, refrescarPorAlerta, refrescarPorAlerta);
    const refetchInterval = sinVivo ? REFRESCO_SIN_VIVO_MS : false;

    /** La primera carga de una pestaña espera a que el esqueleto se llegue a ver. Cambiar un filtro o refrescar no espera. */
    const conEsqueleto = <T,>(pestana: string, pedido: Promise<T>) =>
        conEsqueletoMinimo(pedido, queryClient.getQueriesData({ queryKey: clave(pestana) }).some(([, datos]) => datos !== undefined));

    // Cada pestaña pide lo suyo recién cuando se abre.
    const mandoQ = useQuery({
        queryKey: clave('mando', loteFilter), queryFn: () => conEsqueleto('mando', conHora(getCentroMando(id, rodeoId))),
        enabled: loteListo && activeTab === 'mando', placeholderData: anterior, refetchInterval,
    });
    const saludQ = useQuery({
        queryKey: clave('salud', loteFilter, periodoDias), queryFn: () => conEsqueleto('salud', conHora(getSaludReproduccion(id, periodoDias, rodeoId))),
        enabled: loteListo && activeTab === 'salud', placeholderData: anterior, refetchInterval,
    });
    const resumenQ = useQuery({
        queryKey: clave('resumen', periodoDias), queryFn: () => conEsqueleto('resumen', getResumenEjecutivo(id, periodoDias)),
        enabled: hayEstablecimiento && activeTab === 'ejecutivo', placeholderData: anterior, refetchInterval,
    });
    const mapaQ = useQuery({
        queryKey: clave('mapa'), queryFn: () => getAnimalesMapa(id), enabled: hayEstablecimiento && activeTab === 'mando', refetchInterval,
    });
    // En Hoy solo hacen falta para saber qué animales del mapa son del lote elegido; en Por lote, si no hay ninguno.
    const lotesVacios = !!resumenQ.data?.rodeos.every(r => r.animales === 0);
    const animalesQ = useQuery({
        queryKey: clave('animales'), queryFn: () => getAnimales(id),
        enabled: hayEstablecimiento && (activeTab === 'salud' || (activeTab === 'mando' ? loteFilter !== 'todos' : lotesVacios)),
    });
    const pesosQ = useQuery({
        queryKey: clave('pesos'), queryFn: () => getPesosEstablecimiento(id), enabled: hayEstablecimiento && activeTab === 'salud',
    });

    const consultaActiva = activeTab === 'mando' ? mandoQ : activeTab === 'salud' ? saludQ : resumenQ;
    const actualizando = useIsFetching({ queryKey: ['dashboard'] }) > 0;
    const claseDatos = consultaActiva.isPlaceholderData ? ' dash-desactualizado' : '';

    // Animan lo que cambia con datos nuevos del mismo filtro; al cambiar de filtro es otra lista.
    const contextoDatos = consultaActiva.isPlaceholderData ? 'anterior' : `${activeTab}-${selectedId}-${loteFilter}-${periodoDias}`;
    const indicadoresRef = useListaAnimada<HTMLDivElement>(contextoDatos);
    const colaRef = useListaAnimada<HTMLUListElement>(contextoDatos);
    const celosRef = useListaAnimada<HTMLDivElement>(contextoDatos);
    const alertasSaludRef = useListaAnimada<HTMLDivElement>(contextoDatos);

    const refrescar = () => queryClient.invalidateQueries({ queryKey: ['dashboard'] });

    // Reloj de la página: los tiempos restantes y las antigüedades avanzan aunque no lleguen datos nuevos.
    const [ahora, setAhora] = useState(() => Date.now());
    useEffect(() => {
        const reloj = setInterval(() => setAhora(Date.now()), 60_000);
        return () => clearInterval(reloj);
    }, []);

    // Cuando una ventana abre o vence cambian la cola y los indicadores: se piden de nuevo.
    const datosVentanas = (activeTab === 'salud' ? saludQ : mandoQ).data;
    const ventanaCambio = !!datosVentanas && [...datosVentanas.ventanas, ...('porInseminar' in datosVentanas ? datosVentanas.porInseminar : [])]
        .some(v => segundosRestantes(v.ventana, datosVentanas.recibidoEn, ahora) <= 0);
    useEffect(() => {
        if (ventanaCambio) queryClient.invalidateQueries({ queryKey: ['dashboard'], predicate: q => ['mando', 'salud'].includes(q.queryKey[2] as string) });
    }, [ventanaCambio, queryClient]);

    // ── Filtrado por lote ────────────────────────────────────────────────────
    const animalesFiltrados = useMemo(() =>
        animalesQ.data?.filter(a => a.estadoActual !== 'INACTIVO' && (loteFilter === 'todos' || a.rodeoLoteId === loteFilter)),
        [animalesQ.data, loteFilter]);
    const animalesMapa = useMemo(() => {
        const conPosicion = (mapaQ.data ?? []).filter(a => a.latitud && a.longitud);
        if (loteFilter === 'todos') return conPosicion;
        const delLote = new Set(animalesFiltrados?.map(a => a.id));
        return conPosicion.filter(a => delLote.has(a.id));
    }, [mapaQ.data, animalesFiltrados, loteFilter]);

    const puntosMapa = PUNTOS_MAPA
        .map(p => ({ ...p, animales: animalesMapa.filter(a => estadoPin(a) === p.estado) }))
        .filter(p => p.animales.length > 0);
    const mapaListo = !!mapaQ.data && (loteFilter === 'todos' || !!animalesQ.data);
    const conMapa = mapaListo && (animalesMapa.length > 0 || establecimiento?.latitud != null);

    // ── Salud tab: Partos esperados — vista anual (estilo GitHub) ────────────
    const partosAnio = useMemo(() => {
        const porDia = new Map((saludQ.data?.partos.porDia ?? []).map(d => [d.fecha, d.animales]));
        const clave = (f: Date) =>
            `${f.getFullYear()}-${String(f.getMonth() + 1).padStart(2, '0')}-${String(f.getDate()).padStart(2, '0')}`;

        // 53 columnas (semanas) × 7 filas (lun..dom), arrancando el lunes de esta semana
        const hoy = new Date();
        hoy.setHours(0, 0, 0, 0);
        const lunes = hoy.getDate() - ((hoy.getDay() + 6) % 7);
        const dias = Array.from({ length: 53 * 7 }, (_, i) => {
            const fecha = new Date(hoy.getFullYear(), hoy.getMonth(), lunes + i);
            return { fecha, animales: porDia.get(clave(fecha)) ?? [], pasado: fecha < hoy };
        });
        const maxDia = Math.max(...dias.map(d => d.animales.length), 1);

        return { dias, maxDia };
    }, [saludQ.data]);

    // ── Salud tab: Ganancia de peso (null si todavía no hay datos) ──
    const gananciaPeso = useMemo(() =>
        animalesFiltrados && pesosQ.data ? calcularGananciaPeso(animalesFiltrados, pesosQ.data) : null,
        [animalesFiltrados, pesosQ.data]);

    // Abre el listado de animales filtrado por estos ids; `motivo` se muestra en el chip del filtro
    const verListaAnimales = (lista: { id: number }[], motivo: string) =>
        navigate(urlAnimales(lista.map(a => a.id), motivo));

    // ── Render ────────────────────────────────────────────────────────────────
    const cm = mandoQ.data;
    const ventanasPorEstado = {
        abiertas: cm?.ventanas.filter(v => v.ventana.estado !== 'FUTURA') ?? [],
        futuras: cm?.ventanas.filter(v => v.ventana.estado === 'FUTURA') ?? [],
    };
    const filaVentana = ({ alerta, animal, ventana }: CentroMandoResponse['ventanas'][number], porInseminar: boolean, conBoton = true) => {
        const seg = segundosRestantes(ventana, cm!.recibidoEn, ahora);
        const { tiempo, nivel } = tiempoVentana(ventana.estado, seg, cm!.umbrales.horasVentanaPorVencer);
        const pct = ventana.estado === 'FUTURA' ? 0 : Math.min(100, Math.max(0, ventana.porcentajeTranscurrido));
        return (
            <div key={alerta.id} className="dash-ventana-row">
                {animal
                    ? <Link className="dash-ventana-id" to={`/animales/${animal.id}`}>{nombreAnimal(animal)}</Link>
                    : <span className="dash-ventana-id">{nombreAnimal(animal)}</span>}
                <div className="dash-ventana-bar-track">
                    <div
                        className={`dash-ventana-bar-fill dash-ventana-bar-${nivel}`}
                        style={{ width: `${pct}%` }}
                    />
                </div>
                <div className={`dash-ventana-restante dash-tiempo-${nivel}`}>{tiempo}</div>
                {conBoton && <Button
                    variant={nivel === 'urgente' ? 'vigia' : 'vigia-outline'}
                    size="sm"
                    className="dash-ventana-btn rounded-pill"
                    aria-label={`${porInseminar ? 'Cargar inseminación' : 'Atender celo'}: ${nombreAnimal(animal)}`}
                    onClick={() => atender({ alerta, animal })}
                >
                    {porInseminar ? 'Cargar inseminación' : 'Atender'}
                </Button>}
            </div>
        );
    };
    const filasVentanas = [
        ...(cm?.porInseminar ?? []).map(v => ({ v, grupo: 'Falta inseminar' })),
        ...ventanasPorEstado.abiertas.map(v => ({ v, grupo: cm?.porInseminar.length ? 'Celo sin confirmar' : '' })),
        ...ventanasPorEstado.futuras.map(v => ({ v, grupo: 'Por abrir' })),
    ];
    // Cerrada, la card muestra una sola: la que cierra antes o, si no hay abiertas, la que abre antes.
    const orden = ({ v: { ventana } }: typeof filasVentanas[number]) =>
        (ventana.estado === 'FUTURA' ? 1e9 : 0) + ventana.tiempoRestanteSegundos;
    const proxima = [...filasVentanas].sort((a, b) => orden(a) - orden(b))[0];

    // ── Resolver varias alertas juntas: del mismo tipo, para que la pregunta valga para todas ──
    const tipoDe = (a: AlertaResponse) => esAnestro(a) ? 'ANESTRO' : a.tipo;
    const elegidas = cm?.cola.filter(({ alerta }) => seleccion?.includes(alerta.id)) ?? [];
    const pendientesEnCola = cm?.cola.filter(({ alerta }) => alerta.estado !== 'CONFIRMADA').length ?? 0;
    const sePuedeElegir = (a: AlertaResponse) =>
        a.estado !== 'CONFIRMADA' && !(rol === 'CAMPERO' && a.tipo === 'SALUD') && (elegidas.length === 0 || tipoDe(elegidas[0].alerta) === tipoDe(a));
    /** Al salir de la selección, el foco vuelve a "Elegir varias", que recién ahí existe de nuevo. */
    const volverAElegir = useRef(false);
    const dejarDeElegir = () => {
        if (resolviendo) return;
        volverAElegir.current = true;
        setSeleccion(null);
    };
    const resolverElegidas = async (estado: 'CONFIRMADA' | 'DESCARTADA') => {
        if (resolviendo) return;
        const verbo = estado === 'CONFIRMADA' ? 'Confirmar' : 'Descartar';
        const cuantas = elegidas.length === 1 ? '1 alerta' : `${elegidas.length} alertas`;
        const nombres = elegidas.map(({ animal, alerta }) => nombreAnimal(animal) + yMas(alerta)).join(', ');
        if (!await showConfirm(`${nombres}. No se puede deshacer.`, {
            title: `¿${verbo} ${cuantas}?`, confirmText: verbo, danger: estado === 'DESCARTADA',
        })) return;
        setResolviendo(true);
        const resultados = await Promise.allSettled(elegidas.map(({ alerta }) => updateAlertaEstado(alerta.id, estado)));
        setResolviendo(false);
        const errores = resultados.flatMap((r, i) => r.status === 'rejected' ? [{ id: elegidas[i].alerta.id, motivo: r.reason }] : []);
        // 409: otra persona la procesó antes. No hay nada que volver a intentar.
        const fallaron = errores.filter(e => e.motivo?.response?.status !== 409);
        const yaProcesadas = errores.length - fallaron.length;
        volverAElegir.current = !fallaron.length;
        setSeleccion(fallaron.length ? fallaron.map(e => e.id) : null);
        refrescar();
        if (errores.length) {
            showAlert([
                `Se guardaron ${elegidas.length - errores.length} de ${elegidas.length}.`,
                yaProcesadas > 0 && (yaProcesadas === 1 ? 'A una ya la había procesado otra persona.' : `A ${yaProcesadas} ya las había procesado otra persona.`),
                fallaron.length > 0 && `${mensajeDeError(fallaron[0].motivo, 'Hubo un error al guardar.')} Las que siguen pendientes quedaron elegidas para que pruebes de nuevo.`,
            ].filter(Boolean).join(' '), { title: 'No se guardaron todas', variant: 'error' });
        } else {
            showAviso(`${cuantas} ${estado === 'CONFIRMADA' ? 'confirmada' : 'descartada'}${elegidas.length === 1 ? '' : 's'}`);
        }
    };
    /**
     * La que sigue en la lista desde donde se abrió la alerta; al llegar al final, o si la alerta ya salió de la lista,
     * la primera que quede.
     */
    const siguienteDe = ({ id: alertaId, tipo }: AlertaResponse) => {
        const lista = (activeTab !== 'salud' ? cm?.cola
            : tipo === 'SALUD' ? saludQ.data?.alertasSaludSinAtender : saludQ.data?.ventanas) ?? [];
        const i = lista.findIndex(x => x.alerta.id === alertaId);
        const item = [...lista.slice(i + 1), ...lista.slice(0, Math.max(i, 0))]
            .find(({ alerta }) => !(rol === 'CAMPERO' && alerta.tipo === 'SALUD'));
        return item && {
            texto: `Siguiente: ${nombreAnimal(item.animal)}${yMas(item.alerta)}`,
            alPresionar: () => atender({ alerta: item.alerta, animal: item.animal }),
        };
    };

    // La cobertura cuenta los animales monitoreados; acá, por qué no lo están los demás.
    const problemasCobertura = cm ? [
        { n: cm.cobertura.sinSenial, texto: `sin señal hace más de ${cm.umbrales.horasSinSenial} h`, ids: cm.cobertura.idsSinSenial },
        { n: cm.cobertura.sinCaravana, texto: 'sin caravana', ids: cm.cobertura.idsSinCaravana },
        { n: cm.cobertura.bateriaBaja, texto: `con ${cm.umbrales.bateriaBajaPorcentaje} % de batería o menos`, ids: cm.cobertura.idsBateriaBaja },
        { n: cm.cobertura.calibrando, texto: 'en calibración', ids: cm.cobertura.idsCalibrando },
    ].filter(p => p.n > 0) : [];
    // La calibración es normal: no hay nada para revisar.
    const caravanasARevisar = problemasCobertura.filter(p => p.ids !== cm?.cobertura.idsCalibrando);
    const enlaceCobertura = ({ n, texto, ids }: typeof problemasCobertura[number]) =>
        <Indicador key={texto} ids={ids} motivo={`Caravanas: ${texto}`}>{n} {texto}</Indicador>;
    // Una línea: los tres primeros tipos que haya, de lo más urgente a lo menos, y cuántas son del resto.
    const pendientesPorTipo = cm ? ([
        [cm.alertasPendientes.abigeato, 'posible robo'], [cm.alertasPendientes.celo, 'celo'],
        [cm.alertasPendientes.perimetro, 'perímetro'], [cm.alertasPendientes.salud, 'salud'],
        [cm.alertasPendientes.anestro, 'anestro'], [cm.alertasPendientes.aislamiento, 'aislamiento'],
    ] as const).filter(([n]) => n > 0) : [];
    const pendientesResto = pendientesPorTipo.slice(3).reduce((suma, [n]) => suma + n, 0);
    const sinAnimales = (
        <SinAnimales
            rol={rol}
            enLote={loteFilter !== 'todos'}
            onVerTodos={() => setParam('lote', null)}
        />
    );

    // Si no hay nada que mostrar, hay que esperar a los animales para saber si es que no hay ninguno.
    const cargandoSalud = saludQ.data ? saludQ.data.embudo.totalReproductivos === 0 && animalesQ.isPending : !saludQ.isError;
    const cargandoResumen = resumenQ.data ? lotesVacios && animalesQ.isPending : !resumenQ.isError;

    // ── Por lote y equipo view ────────────────────────────────────────────
    function ResumenEjecutivoView() {
        const re = resumenQ.data;
        if (!re || cargandoResumen) return null;

        if (lotesVacios) {
            if (animalesQ.data?.every(a => a.estadoActual === 'INACTIVO')) return <SinAnimales rol={rol} enLote={false} onVerTodos={() => {}} />;
        }

        const maxHist = Math.max(...re.equipo.tiempoAtencion.map(b => b.alertas), 1);

        return (
            <>
                <section className="dash-exec-hero" aria-labelledby="dash-lotes-titulo">
                    <div className="dash-card-header">
                        <h2 className="dash-card-title" id="dash-lotes-titulo">
                            <i className="bi bi-table" />
                            Información por lote
                        </h2>
                        <Ayuda>
                            {`El triángulo marca lo que hay que revisar: menos de ${COBERTURA_LOTE_MIN} % de caravanas funcionando, `
                                + `alertas cada 100 animales más de ${Math.round((ALERTAS_100_FACTOR - 1) * 100)} % por encima del promedio (${re.promedio.alertasCada100}), `
                                + `o más de ${VACIAS_LOTE_MAX} % de vacías hace más de ${re.umbrales.diasVaciaLarga} días.`}
                        </Ayuda>
                    </div>
                    <TablaLotes re={re} />
                </section>

                {/* ── GRID INFERIOR: tendencias + equipo ───────────────── */}
                <div className="dash-exec-bottom-grid">

                    {/* ── IDEA 8: Tendencia 8 semanas ──────────────────── */}
                    <div className="dash-card">
                        <div className="dash-card-header">
                            <h2 className="dash-card-title">
                                <i className="bi bi-graph-up" />
                                Tendencia de alertas · 8 semanas
                            </h2>
                        </div>

                        {re.tendencia.tipos.every(t => re.tendencia.datos[t].every(v => v === 0)) ? (
                            <p className="dash-no-items">
                                <i className="bi bi-bar-chart" style={{ color: '#94A3B8' }} />
                                Sin datos de alertas en las últimas 8 semanas
                            </p>
                        ) : (
                            <TrendChart
                                datos={re.tendencia.datos}
                                semanas={re.tendencia.semanas}
                                tipos={re.tendencia.tipos}
                            />
                        )}
                    </div>

                    {/* ── IDEA 9: ¿Está actuando el equipo? ────────────── */}
                    <div className="dash-card">
                        <div className="dash-card-header">
                            <h2 className="dash-card-title">
                                <i className="bi bi-people-fill" />
                                ¿Está actuando el equipo?
                            </h2>
                        </div>

                        <div className="dash-team-kpis">
                            <div className="dash-team-kpi">
                                <span className="dash-team-kpi-label">En cola</span>
                                <span className="dash-team-kpi-val">{re.equipo.enCola}</span>
                            </div>
                            <div className="dash-team-kpi">
                                <span className="dash-team-kpi-label">Atendidas</span>
                                <span className="dash-team-kpi-val">{re.equipo.totalGeneradas > 0 ? `${re.equipo.porcentajeAtendidas}%` : '—'}</span>
                                <span className="dash-team-kpi-sub">de las generadas</span>
                            </div>
                            <div className="dash-team-kpi">
                                <span className="dash-team-kpi-label">Descartadas</span>
                                <span className="dash-team-kpi-val">{re.equipo.totalAtendidas > 0 ? `${re.equipo.porcentajeDescartadas}%` : '—'}</span>
                                <span className="dash-team-kpi-sub">de las atendidas</span>
                            </div>
                        </div>

                        <div className="dash-team-hist-label">
                            Tiempo de atención <Ayuda>Desde que se generó la alerta hasta que se confirmó o descartó.</Ayuda>
                        </div>
                        {re.equipo.totalAtendidas === 0 ? (
                            <p className="dash-no-items">
                                <i className="bi bi-hourglass" style={{ color: '#94A3B8' }} />
                                Sin alertas atendidas en los últimos {periodoDias} días
                            </p>
                        ) : (
                            <div className="dash-team-hist">
                                {re.equipo.tiempoAtencion.map(bucket => (
                                    <div key={bucket.rango} className="dash-team-hist-bar-wrap">
                                        <span className="dash-team-hist-count">{bucket.alertas}</span>
                                        <div
                                            className="dash-team-hist-bar"
                                            style={{ height: `${Math.round((bucket.alertas / maxHist) * 52)}px` }}
                                            title={`${bucket.alertas} alertas`}
                                        />
                                        <span className="dash-team-hist-bar-label">{bucket.rango}</span>
                                    </div>
                                ))}
                            </div>
                        )}
                    </div>
                </div>

            </>
        );
    }

    // ── Salud y reproducción del rodeo view ──────────────────────────────
    function SaludReproduccionView() {
        const sr = saludQ.data;
        if (!sr || cargandoSalud) return null;
        // Sin animales, los ceros y los tildes verdes parecerían buenas noticias.
        if (sr.embudo.totalReproductivos === 0) {
            if (animalesFiltrados?.length === 0) return sinAnimales;
        }

        const d = sr.desempenyo;
        // Semana "dd/mm" desde su primer día ('YYYY-MM-DD')
        const semanasPartos = sr.partos.semanas.map(s => ({
            label: `${s.desde.slice(8, 10)}/${s.desde.slice(5, 7)}`,
            count: s.animales.length,
            animales: s.animales,
        }));
        const maxParto = Math.max(...semanasPartos.map(s => s.count), 1);
        const maxDesempenyo = Math.max(d.celosDetectados, d.celosAtendidos, d.inseminadas, d.gestantes, 1);

        return (
            <>
                {/* ── GRID PRINCIPAL (2 cols) ─────────────────────────────── */}
                <div className="dash-salud-main-grid">

                    <div className="dash-card">
                        <div className="dash-card-header">
                            <h2 className="dash-card-title">
                                <i className="bi bi-clock-history" />
                                Celos sin atender
                            </h2>
                        </div>
                        {/* Celos con ventana abierta o por abrir: lo más urgente del rodeo reproductivo, primero */}
                        <div className="dash-salud-revisar-section" ref={celosRef}>
                            {sr.ventanas.length === 0 ? (
                                <p className="dash-no-items">
                                    <i className="bi bi-check-circle-fill" />
                                    {' '}Sin celos pendientes
                                </p>
                            ) : (
                                sr.ventanas.slice(0, CELOS_MAX).map(({ alerta, animal, ventana }) => {
                                    const seg = segundosRestantes(ventana, sr.recibidoEn, ahora);
                                    const { nivel } = tiempoVentana(ventana.estado, seg, sr.umbrales.horasVentanaPorVencer);
                                    return (
                                        <button
                                            key={alerta.id}
                                            type="button"
                                            className="dash-salud-revisar-row"
                                            data-clave={alerta.id}
                                            onClick={() => abrirAlerta({ alerta, animal })}
                                        >
                                            <span className="dash-salud-revisar-nombre">{nombreAnimal(animal)}</span>
                                            <span className={`dash-salud-revisar-tiempo dash-tiempo-${nivel}`}>
                                                {ventana.estado === 'FUTURA' ? 'Abre' : 'Cierra'} en {formatMinutos(seg / 60)}
                                            </span>
                                            <Atender />
                                        </button>
                                    );
                                })
                            )}
                            {sr.ventanas.length > CELOS_MAX && (
                                <button className="dash-ver-todas-btn" onClick={() => setActiveTab('mando')}>
                                    Ver {sr.ventanas.length - CELOS_MAX} más en Hoy
                                </button>
                            )}
                        </div>
                    </div>

                    {/* ── DERECHA: Animales a revisar ─────────────────────── */}
                    <div className="dash-card">
                        <div className="dash-card-header">
                            <h2 className="dash-card-title">
                                <i className="bi bi-heart-pulse-fill" />
                                Animales a revisar
                            </h2>

                        </div>

                        {/* Sub-sección: Alertas sin atender */}
                        <div className="dash-salud-revisar-section" ref={alertasSaludRef}>
                            <span className="dash-salud-revisar-seclabel">Alertas sin atender</span>
                            {sr.alertasSaludSinAtender.length === 0 ? (
                                <p className="dash-no-items">
                                    <i className="bi bi-check-circle-fill" />
                                    {' '}Sin alertas de salud pendientes
                                </p>
                            ) : (
                                sr.alertasSaludSinAtender.slice(0, REVISAR_MAX).map(({ alerta, animal }) => {
                                    const h = horasDesde(alerta.tsGeneracion, ahora);
                                    return (
                                        <button
                                            key={alerta.id}
                                            type="button"
                                            className="dash-salud-revisar-row"
                                            data-clave={alerta.id}
                                            onClick={() => abrirAlerta({ alerta, animal })}
                                        >
                                            <span className="dash-salud-revisar-estado"><SeveridadBadge severidad={alerta.severidad} size="sm" /></span>
                                            <span className="dash-salud-revisar-nombre">{nombreAnimal(animal)}</span>
                                            <span className={`dash-salud-revisar-tiempo ${h > sr.umbrales.horasSaludSinAtender ? 'dash-tiempo-warning' : ''}`}>
                                                Hace {formatMinutos(h * 60)}
                                            </span>
                                            {/* El backend no deja que el campero procese alertas sanitarias */}
                                            <Atender texto={rol === 'CAMPERO' ? 'Ver' : undefined} />
                                        </button>
                                    );
                                })
                            )}
                            {sr.alertasSaludSinAtender.length > REVISAR_MAX && (
                                <button className="dash-ver-todas-btn" onClick={() => navigate(urlAlertasDe('SALUD'))}>
                                    Ver {sr.alertasSaludSinAtender.length - REVISAR_MAX} más en Alertas
                                </button>
                            )}
                        </div>

                        <div className="dash-salud-revisar-divider" />

                        {/* Sub-sección: En observación / enfermos */}
                        <div className="dash-salud-revisar-section">
                            <span className="dash-salud-revisar-seclabel">En observación / enfermos</span>
                            {sr.enObservacion.length === 0 ? (
                                <p className="dash-no-items">
                                    <i className="bi bi-check-circle-fill" />
                                    {' '}Ningún animal registrado como enfermo o en observación
                                </p>
                            ) : (
                                sr.enObservacion.slice(0, REVISAR_MAX).map(({ animal: a, estadoSalud, ultimaIntervencionTipo, diasSinIntervencion: diasSinRevision }) => {
                                    const esEnfermo = estadoSalud === 'ENFERMO';
                                    const sinRevisionLargo = diasSinRevision === null || diasSinRevision > 14;
                                    return (
                                        <Link key={a.id} className="dash-salud-revisar-row" to={`/animales/${a.id}`}>
                                            <span className="dash-salud-revisar-estado">
                                                <EstadoBadge tono={esEnfermo ? 'rojo' : 'ambar'}>{esEnfermo ? 'Enfermo' : 'En observación'}</EstadoBadge>
                                            </span>
                                            <span className="dash-salud-revisar-nombre">{nombreAnimal(a)}</span>
                                            <span className="dash-salud-revisar-lote">{a.rodeoLoteNombre ?? ''}</span>
                                            <span
                                                className={`dash-salud-revisar-dias ${sinRevisionLargo ? 'dash-tiempo-warning' : ''}`}
                                                title={ultimaIntervencionTipo ? `Última intervención: ${TIPO_INTERVENCION_LABEL[ultimaIntervencionTipo]}` : undefined}
                                            >
                                                {diasSinRevision !== null ? `${dias(diasSinRevision)} sin intervenciones` : 'sin intervenciones'}
                                            </span>
                                            <IrA />
                                        </Link>
                                    );
                                })
                            )}
                            {sr.enObservacion.length > REVISAR_MAX && (
                                <button className="dash-ver-todas-btn" onClick={() => verListaAnimales(sr.enObservacion.map(o => o.animal), 'Enfermos o en observación')}>
                                    Ver los {sr.enObservacion.length} animales
                                </button>
                            )}
                        </div>
                    </div>

                    <CardPlegable icono="bi-diagram-3-fill" titulo="Estado reproductivo del rodeo" className="dash-estado-card">

                        {sr.embudo.totalReproductivos === 0 ? (
                            <p className="dash-no-items">Sin animales reproductivos registrados</p>
                        ) : (
                            <>
                                {/* Barra horizontal */}
                                <div className="dash-embudo-bar-wrap">
                                    {Object.entries(sr.embudo.distribucion)
                                        .filter(([, v]) => v > 0)
                                        .map(([estado, count]) => (
                                            <div
                                                key={estado}
                                                className={`dash-embudo-seg dash-embudo-${estado.toLowerCase()}`}
                                                style={{ flex: count }}
                                                title={`${ESTADO_REPRODUCTIVO_LABEL[estado] ?? estado.replace('_', ' ')}: ${count}`}
                                            />
                                        ))}
                                </div>
                                <div className="dash-embudo-legend">
                                    {Object.entries(sr.embudo.distribucion).filter(([, v]) => v > 0).map(([estado, count]) => (
                                        <span key={estado} className="dash-embudo-leg-item">
                                            <span
                                                className={`dash-dot dash-embudo-${estado.toLowerCase()}`}
                                                style={{ display: 'inline-block', width: 8, height: 8, borderRadius: '50%' }}
                                            />
                                            {ESTADO_REPRODUCTIVO_LABEL[estado] ?? estado.replace('_', ' ')}
                                            <strong>{count}</strong>
                                        </span>
                                    ))}
                                </div>

                                {/* Excepciones */}
                                <div className="dash-salud-excepciones">
                                    <span className="dash-salud-exc-header">Excepciones que necesitan decisión</span>

                                    <div className="dash-salud-exc-row">
                                        <div className="dash-salud-exc-desc">
                                            <span className="dash-salud-exc-state vacia">VACÍA</span>
                                            {' '}con más de {sr.umbrales.diasVaciaLarga} días abiertos
                                        </div>
                                        <div className="dash-salud-exc-action">
                                            {sr.embudo.vaciasLargas.length === 0 ? <strong>0</strong> : (
                                                <button
                                                    className="dash-ver-todas-btn" aria-label={`${verAnimales(sr.embudo.vaciasLargas.length)}: vacías con muchos días abiertos`}
                                                    onClick={() => verListaAnimales(sr.embudo.vaciasLargas, `Vacías con más de ${sr.umbrales.diasVaciaLarga} días abiertos`)}
                                                >
                                                    {verAnimales(sr.embudo.vaciasLargas.length)}
                                                </button>
                                            )}
                                        </div>
                                    </div>

                                    <div className="dash-salud-exc-row">
                                        <div className="dash-salud-exc-desc">
                                            <span className="dash-salud-exc-state inseminada">INSEMINADA</span>
                                            {' '}sin diagnóstico hace más de {sr.umbrales.diasDiagnosticoInseminada} días
                                        </div>
                                        <div className="dash-salud-exc-action">
                                            {sr.embudo.inseminadasSinDiagnostico.length === 0 ? <strong>0</strong> : (
                                                <button
                                                    className="dash-ver-todas-btn" aria-label={`${verAnimales(sr.embudo.inseminadasSinDiagnostico.length)}: inseminadas sin diagnóstico`}
                                                    onClick={() => verListaAnimales(sr.embudo.inseminadasSinDiagnostico, `Inseminadas sin diagnóstico hace más de ${sr.umbrales.diasDiagnosticoInseminada} días`)}
                                                >
                                                    {verAnimales(sr.embudo.inseminadasSinDiagnostico.length)}
                                                </button>
                                            )}
                                        </div>
                                    </div>

                                    <div className="dash-salud-exc-row">
                                        <div className="dash-salud-exc-desc">
                                            <span className="dash-salud-exc-state anestro">ANESTRO</span>
                                            {' '}con alerta sin intervención
                                        </div>
                                        <div className="dash-salud-exc-action">
                                            {sr.embudo.anestroSinIntervencion.length === 0 ? <strong>0</strong> : (
                                                <button
                                                    className="dash-ver-todas-btn" aria-label={`${verAnimales(sr.embudo.anestroSinIntervencion.length)}: anestro sin intervención`}
                                                    onClick={() => verListaAnimales(sr.embudo.anestroSinIntervencion, 'Anestro con alerta sin intervención')}
                                                >
                                                    {verAnimales(sr.embudo.anestroSinIntervencion.length)}
                                                </button>
                                            )}
                                        </div>
                                    </div>
                                </div>

                                <div className="dash-salud-completitud">
                                    {sr.embudo.completitudPorcentaje}% de los animales tiene su estado reproductivo registrado
                                </div>
                            </>
                        )}
                    </CardPlegable>
                </div>

                {/* ── STRIP DE 4 KPIs ────────────────────────────────────── */}
                <div className="dash-salud-kpi-row" ref={indicadoresRef}>
                    <div className="dash-salud-kpi" data-clave="dias" data-valor={sr.indicadores.diasAbiertosPromedio}>
                        <span className="dash-salud-kpi-label">Días abiertos (promedio) <Ayuda>Días que pasaron desde el último parto registrado en las vacas sin preñez confirmada.</Ayuda></span>
                        <span className="dash-salud-kpi-val">{sr.indicadores.vacasAbiertas > 0 ? sr.indicadores.diasAbiertosPromedio : '—'}</span>
                        <Indicador className="dash-salud-kpi-sub" ids={sr.indicadores.idsVacasAbiertas} motivo="Vacas abiertas con parto registrado">
                            {sr.indicadores.vacasAbiertas > 0 ? `${sr.indicadores.vacasAbiertas} ${sr.indicadores.vacasAbiertas === 1 ? 'vaca abierta' : 'vacas abiertas'}` : 'sin vacas abiertas'}
                        </Indicador>
                    </div>
                    <div className="dash-salud-kpi" data-clave="perdidas" data-valor={d.ventanasPerdidas}>
                        <span className="dash-salud-kpi-label">Ventanas perdidas ({periodoDias} días) <Ayuda>{AYUDA_VENTANAS_PERDIDAS}</Ayuda></span>
                        <Indicador ids={d.idsVentanasPerdidas} motivo={`Ventanas perdidas en ${periodoDias} días`} className={`dash-salud-kpi-val ${d.ventanasPerdidas > 0 ? 'dash-salud-kpi-warn' : ''}`}>
                            {d.celosDetectados > 0 ? `${Math.round((d.ventanasPerdidas / d.celosDetectados) * 100)}%` : '—'}
                        </Indicador>
                        <span className="dash-salud-kpi-sub">
                            {d.celosDetectados > 0 ? `${d.ventanasPerdidas} de ${d.celosDetectados} celos` : 'sin celos detectados'}
                        </span>
                    </div>
                    <div className="dash-salud-kpi" data-clave="salud" data-valor={sr.indicadores.saludSinAtender}>
                        <span className="dash-salud-kpi-label">Salud sin atender (más de {sr.umbrales.horasSaludSinAtender} h)</span>
                        <Numero to={sr.indicadores.saludSinAtender > 0 && urlAlertasDe('SALUD')} titulo="Ver las alertas de salud pendientes" className={`dash-salud-kpi-val ${sr.indicadores.saludSinAtender > 0 ? 'dash-salud-kpi-warn' : ''}`}>
                            {sr.indicadores.saludSinAtender}
                        </Numero>
                        <span className="dash-salud-kpi-sub">
                            {sr.alertasSaludSinAtender.length > 0 ? `de ${sr.alertasSaludSinAtender.length} sin atender en total` : 'sin alertas de salud pendientes'}
                        </span>
                    </div>
                    <div className="dash-salud-kpi" data-clave="calibracion" data-valor={sr.indicadores.animalesEnCalibracion}>
                        <span className="dash-salud-kpi-label">En calibración <Ayuda>Caravanas recién puestas: VigIA todavía está aprendiendo cómo se mueve normalmente cada animal y todavía no genera alertas sanitarias.</Ayuda></span>
                        <Indicador ids={sr.indicadores.idsEnCalibracion} motivo={'En calibración'} className={`dash-salud-kpi-val ${sr.indicadores.animalesEnCalibracion === 0 ? 'dash-salud-kpi-muted' : ''}`}>
                            {sr.indicadores.animalesEnCalibracion}
                        </Indicador>
                    </div>
                </div>

                {/* ── GRID MEDIO (2 cols) ─────────────────────────────────── */}
                <div className="dash-salud-mid-grid">

                    {/* ── IZQUIERDA: Partos esperados ──────────────────────── */}
                    <CardPlegable icono="bi-calendar2-event-fill" titulo="Partos esperados" className="dash-partos-card">
                        <div className="dash-lote-filter">
                            <i className="bi bi-calendar3" style={{ fontSize: '0.7rem' }} />
                            <select
                                className="dash-lote-select"
                                value={partosVista}
                                onChange={e => setParam('partos', e.target.value === 'anio' ? 'anio' : null)}
                                aria-label="Vista de partos esperados"
                            >
                                <option value="semanas">Próximas 12 semanas</option>
                                <option value="anio">Próximo año</option>
                            </select>
                        </div>

                        {sr.partos.totalGestantes === 0 ? (
                            <p className="dash-no-items">Sin animales gestantes registrados</p>
                        ) : (
                            <>
                                {partosVista === 'anio' ? (
                                    // Dos mitades de ~6 meses: lado a lado en PC, apiladas en celular
                                    <div className="dash-partos-anio">
                                        {[0, 27].map(desde => {
                                            const semanas = Array.from({ length: Math.min(27, 53 - desde) }, (_, k) => desde + k);
                                            return (
                                                <div key={desde} className="dash-partos-anio-mitad">
                                                    <div className="dash-partos-anio-meses">
                                                        {semanas.map(w => {
                                                            const primero = partosAnio.dias.slice(w * 7, w * 7 + 7).find(d => d.fecha.getDate() === 1);
                                                            return (
                                                                <span key={w}>
                                                                    {primero?.fecha.toLocaleDateString('es-AR', { month: 'short' })}
                                                                </span>
                                                            );
                                                        })}
                                                    </div>
                                                    <div className="dash-partos-anio-grid">
                                                        {partosAnio.dias.slice(desde * 7, (desde + semanas.length) * 7).map(d => {
                                                            const n = d.animales.length;
                                                            const nivel = n === 0 ? 0 : Math.ceil((n / partosAnio.maxDia) * 4);
                                                            const fecha = formatDiaMes(d.fecha);
                                                            const clase = `dash-partos-cell ${d.pasado ? 'dash-partos-cell-off' : `dash-partos-cell-n${nivel}`}`;
                                                            if (d.pasado || n === 0) return <div key={d.fecha.toDateString()} className={clase} title={d.pasado ? undefined : fecha} />;
                                                            const texto = `${fecha}: ${partosEsperados(n)}`;
                                                            return (
                                                                <div key={d.fecha.toDateString()} className={clase}>
                                                                    {/* En pantallas táctiles no se muestra: queda el color, y los días se abren desde la lista */}
                                                                    <button
                                                                        type="button"
                                                                        className="dash-partos-dia"
                                                                        aria-label={texto}
                                                                        title={tooltipPartos(texto, d.animales)}
                                                                        onClick={() => verListaAnimales(d.animales, `Parto esperado el ${fecha}`)}
                                                                    />
                                                                </div>
                                                            );
                                                        })}
                                                    </div>
                                                </div>
                                            );
                                        })}
                                        <div className="dash-partos-escala" aria-hidden>
                                            Menos partos
                                            {[1, 2, 3, 4].map(n => <span key={n} className={`dash-partos-cell dash-partos-cell-n${n}`} />)}
                                            Más partos
                                        </div>
                                        <ListaPartos
                                            filas={partosAnio.dias.filter(d => !d.pasado && d.animales.length > 0).map(d => ({
                                                texto: formatDiaMes(d.fecha), motivo: `Parto esperado el ${formatDiaMes(d.fecha)}`, animales: d.animales,
                                            }))}
                                            onVer={verListaAnimales}
                                            verTodos={{ texto: 'Ver todos los partos del año', motivo: 'Partos esperados en el próximo año' }}
                                        />
                                    </div>
                                ) : (
                                    <>
                                    <div className="dash-partos-chart">
                                        {semanasPartos.map((sem, i) => {
                                            const contenido = (
                                                <>
                                                    <span className="dash-partos-bar-count">{sem.count > 0 && sem.count}</span>
                                                    <span className="dash-partos-bar-track">
                                                        <span className="dash-partos-bar-fill" style={{ height: `${Math.round((sem.count / maxParto) * 100)}%` }} />
                                                    </span>
                                                    <span className="dash-partos-bar-label">{i % 3 === 0 && sem.label}</span>
                                                </>
                                            );
                                            if (sem.count === 0) return <div key={sem.label} className="dash-partos-bar-col">{contenido}</div>;
                                            const texto = `Semana del ${sem.label}: ${partosEsperados(sem.count)}`;
                                            return (
                                                <button
                                                    key={sem.label}
                                                    type="button"
                                                    className="dash-partos-bar-col"
                                                    aria-label={texto}
                                                    title={tooltipPartos(texto, sem.animales)}
                                                    onClick={() => verListaAnimales(sem.animales, `Parto esperado en la semana del ${sem.label}`)}
                                                >
                                                    {contenido}
                                                </button>
                                            );
                                        })}
                                    </div>
                                    <ListaPartos
                                        filas={semanasPartos.filter(s => s.count > 0).map(s => ({
                                            texto: `Semana del ${s.label}`, motivo: `Parto esperado en la semana del ${s.label}`, animales: s.animales,
                                        }))}
                                        onVer={verListaAnimales}
                                        verTodos={{ texto: 'Ver todos los partos de las 12 semanas', motivo: 'Partos esperados en las próximas 12 semanas' }}
                                    />
                                    </>
                                )}
                                <div className="dash-partos-sub">
                                    {sr.partos.gestantesSinFecha > 0 && (
                                        <span className="dash-partos-subfecha">{sr.partos.gestantesSinFecha} sin fecha de inseminación</span>
                                    )}
                                    {sr.partos.vencidos.length > 0 && (
                                        <span className="dash-partos-subfecha">
                                            {sr.partos.gestantesSinFecha > 0 && ' · '}<Indicador ids={sr.partos.vencidos.map(a => a.id)} motivo="Fecha de parto vencida">{sr.partos.vencidos.length} con fecha de parto vencida</Indicador>
                                        </span>
                                    )}
                                </div>
                            </>
                        )}
                    </CardPlegable>

                    {/* ── DERECHA: Desempeño reproductivo ──────────────────── */}
                    <CardPlegable icono="bi-bar-chart-steps" titulo="Desempeño reproductivo">

                        {d.reproductivos === 0 ? (
                            <p className="dash-no-items">Sin animales reproductivos registrados</p>
                        ) : (
                            <>
                                <div className="dash-desempenyo-funnel">
                                    {[
                                        { label: 'Celo detectado', val: d.celosDetectados },
                                        { label: 'Confirmado', val: d.celosAtendidos },
                                        { label: 'Inseminado', val: d.inseminadas },
                                        { label: 'Gestante', val: d.gestantes },
                                    ].map(row => (
                                        <div key={row.label} className="dash-desempenyo-row">
                                            <span className="dash-desempenyo-label">{row.label}</span>
                                            <div className="dash-desempenyo-bar-track">
                                                <div
                                                    className="dash-desempenyo-bar-fill"
                                                    style={{ width: `${Math.round((row.val / maxDesempenyo) * 100)}%` }}
                                                />
                                            </div>
                                            <span className="dash-desempenyo-val">{row.val}</span>
                                        </div>
                                    ))}
                                </div>
                                {d.celosDescartados + d.inseminadasSinDiagnostico > 0 && (
                                    <div className="dash-desempenyo-note">
                                        {[
                                            d.celosDescartados > 0 && `${d.celosDescartados} ${d.celosDescartados === 1 ? 'celo descartado' : 'celos descartados'}`,
                                            d.inseminadasSinDiagnostico > 0 && `${d.inseminadasSinDiagnostico} ${d.inseminadasSinDiagnostico === 1 ? 'inseminada' : 'inseminadas'} sin diagnóstico`,
                                        ].filter(Boolean).join(' · ')}
                                    </div>
                                )}
                            </>
                        )}
                    </CardPlegable>
                </div>

                <div className="dash-salud-bottom-grid">

                    {/* ── Reincidencia (Idea 13) ───────────────────────────── */}
                    <CardPlegable icono="bi-arrow-repeat" titulo="Reincidencia" ayuda="Animales con 2 o más alertas en el período, y lotes con 2 o más salidas de perímetro.">
                        {sr.reincidencia.animales.length === 0 && sr.reincidencia.lotes.length === 0 ? (
                            <p className="dash-no-items">
                                <i className="bi bi-check-circle-fill" />
                                {' '}Sin reincidentes en {periodoDias} días
                            </p>
                        ) : (
                            <>
                                {sr.reincidencia.animales.map((item, i) => (
                                    <FilaAnimal key={i} animal={item.animal} className="dash-salud-reincidencia-row">
                                        <span className="dash-salud-reincidencia-nombre">{nombreAnimal(item.animal)}</span>
                                        <span className="dash-salud-reincidencia-count">{item.alertas} alertas en {periodoDias} días</span>
                                    </FilaAnimal>
                                ))}
                                {sr.reincidencia.lotes.length > 0 && (
                                    <>
                                        <div className="dash-salud-revisar-divider" />
                                        {sr.reincidencia.lotes.map((item, i) => (
                                            <Fila key={i} to={item.id && `/animales?rodeo=${item.id}`} className="dash-salud-reincidencia-row">
                                                <span className="dash-salud-reincidencia-nombre">{item.nombre}</span>
                                                <span className="dash-salud-reincidencia-count">{item.salidas} salidas de perímetro</span>
                                            </Fila>
                                        ))}
                                    </>
                                )}
                            </>
                        )}
                    </CardPlegable>

                    {/* ── Última intervención (Idea 11) ─────────────────────── */}
                    <CardPlegable icono="bi-clock-history" titulo="Última intervención">

                        <>
                                {sr.ultimaIntervencion.masReciente ? (
                                    <FilaAnimal animal={sr.ultimaIntervencion.masReciente.animal} className="dash-salud-interv-ultima">
                                        <span>
                                            <strong>{TIPO_INTERVENCION_LABEL[sr.ultimaIntervencion.masReciente.tipo]}</strong>
                                            {' · '}{nombreAnimal(sr.ultimaIntervencion.masReciente.animal)}
                                            {' · '}{sr.ultimaIntervencion.masReciente.interventor ?? '—'}
                                            {' · '}hace {formatMinutos(horasDesde(sr.ultimaIntervencion.masReciente.fechaHora, ahora) * 60)}
                                        </span>
                                    </FilaAnimal>
                                ) : (
                                    <p className="dash-no-items">Sin intervenciones registradas</p>
                                )}

                                {sr.ultimaIntervencion.sinIntervencionHaceMas.length > 0 && (
                                    <div className="dash-salud-interv-note">Más tiempo sin intervenciones</div>
                                )}
                                {sr.ultimaIntervencion.sinIntervencionHaceMas.map(item => (
                                    <Link key={item.animal.id} className="dash-salud-interv-row" to={`/animales/${item.animal.id}`}>
                                        <span className="dash-salud-interv-nombre">{nombreAnimal(item.animal)}</span>
                                        {item.dias !== null && (
                                            <div className="dash-salud-interv-bar-wrap">
                                                <div className="dash-salud-interv-bar" style={{ width: `${Math.min(100, Math.round((item.dias / 60) * 100))}%` }} />
                                            </div>
                                        )}
                                        <span className="dash-salud-interv-dias">{item.dias !== null ? dias(item.dias) : 'Nunca'}</span>
                                        <IrA />
                                    </Link>
                                ))}
                        </>
                    </CardPlegable>

                    {/* ── Ganancia de peso (Idea 17) ────────────────────────── */}
                    <CardPlegable icono="bi-graph-up-arrow" titulo="Ganancia de peso">
                        {gananciaPeso === null ? (
                            pesosQ.isError || animalesQ.isError
                                ? <p className="dash-no-items">
                                    No se pudieron cargar las pesadas
                                    <button className="dash-ver-todas-btn" onClick={() => { pesosQ.refetch(); animalesQ.refetch(); }}>Reintentar</button>
                                </p>
                                : <PageSpinner size="sm" className="p-3" />
                        ) : (
                            <>
                                {gananciaPeso.adpvMediana === null ? (
                                    <p className="dash-no-items">
                                        Hacen falta al menos 2 pesadas por animal, la última en los últimos {DIAS_PESADA_VIGENTE} días
                                    </p>
                                ) : (
                                    <>
                                        <div className="dash-peso-headline">
                                            <span className="dash-salud-kpi-label">
                                                Aumento diario{' '}
                                                <Ayuda>{ADPV_AYUDA}</Ayuda>
                                            </span>
                                            <span className="dash-salud-kpi-val">
                                                {gananciaPeso.adpvMediana.toLocaleString('es-AR', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}
                                                <span className="dash-peso-unidad"> kg/día</span>
                                            </span>
                                            {gananciaPeso.variacion !== null && (
                                                <span className={`dash-peso-variacion ${gananciaPeso.variacion >= 0 ? 'dash-peso-variacion-sube' : 'dash-peso-variacion-baja'}`}>
                                                    <i className={`bi bi-arrow-${gananciaPeso.variacion >= 0 ? 'up' : 'down'}`} aria-hidden />{' '}
                                                    {Math.abs(gananciaPeso.variacion).toLocaleString('es-AR', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}
                                                    {' '}kg/día {gananciaPeso.variacion >= 0 ? 'más' : 'menos'} que hace {DIAS_COMPARACION} días
                                                </span>
                                            )}
                                            <span className="dash-salud-kpi-sub">
                                                {gananciaPeso.n} {gananciaPeso.n === 1 ? 'animal' : 'animales'}
                                            </span>
                                        </div>

                                        <div className="dash-embudo-bar-wrap">
                                            {GRUPOS_PESO.map(g => gananciaPeso[g.key].length > 0 && (
                                                <div
                                                    key={g.key}
                                                    className={`dash-embudo-seg dash-peso-${g.key}`}
                                                    style={{ flex: gananciaPeso[g.key].length }}
                                                    title={`${g.label}: ${gananciaPeso[g.key].length}`}
                                                />
                                            ))}
                                        </div>
                                        <div className="dash-embudo-legend">
                                            {GRUPOS_PESO.map(g => (
                                                <span key={g.key} className="dash-embudo-leg-item">
                                                    <span className={`dash-dot dash-peso-${g.key}`} style={{ display: 'inline-block', width: 8, height: 8, borderRadius: '50%' }} />
                                                    {g.label}{' '}
                                                    {g.key !== 'pierde' || gananciaPeso.pierde.length === 0 ? gananciaPeso[g.key].length : (
                                                        <button className="dash-ver-todas-btn" aria-label={`${verAnimales(gananciaPeso.pierde.length)}: pierden peso`} onClick={() => verListaAnimales(gananciaPeso.pierde, `Pierden peso (menos de ${ADPV_PIERDE.toLocaleString('es-AR')} kg por día)`)}>
                                                            {verAnimales(gananciaPeso.pierde.length)}
                                                        </button>
                                                    )}
                                                </span>
                                            ))}
                                        </div>
                                    </>
                                )}
                                <div className={`dash-salud-completitud ${gananciaPeso.cobertura.total > 0 && gananciaPeso.cobertura.pct < COBERTURA_BAJA_PCT ? 'dash-salud-peso-cobertura-baja' : ''}`}>
                                    Pesados en los últimos {DIAS_COBERTURA} días: {gananciaPeso.cobertura.pesados} de {gananciaPeso.cobertura.total} ({gananciaPeso.cobertura.pct} %)
                                </div>
                            </>
                        )}
                    </CardPlegable>
                </div>
            </>
        );
    }

    // ── Render ────────────────────────────────────────────────────────────
    if (!selectedId) {
        return (
            <div className="vigia-page-container dashboard-page">
                {cargaEstablecimientos === 'cargando' ? <PageSpinner /> : cargaEstablecimientos === 'error' ? (
                    <AvisoCarga
                        error
                        datosDe={null}
                        titulo="No se pudieron cargar los establecimientos."
                        reintentando={false}
                        onReintentar={cargarEstablecimientos}
                    />
                ) : (
                    <div className="dash-empty">
                        <i className="bi bi-info-circle me-2" />
                        Seleccioná un establecimiento en la barra de navegación.
                    </div>
                )}
            </div>
        );
    }

    return (
        <div className="vigia-page-container dashboard-page">

            {/* ── Header compartido ───────────────────────────────────────── */}
            <div className="dash-header">
                <div className="dash-header-left">
                    <h1 className="vigia-page-title">{TITULO_PESTANA[activeTab]}</h1>
                </div>
                {/* flex-wrap: en mobile, si los filtros + Refrescar no entran, Refrescar baja de fila en vez de desbordar */}
                <div className="dash-header-controles">
                    {/* Filtro por lote — visible en Hoy y Salud. Siempre montado, para que el encabezado no salte al cargar */}
                    {(activeTab === 'mando' || activeTab === 'salud') && (
                        <div className="dash-lote-filter">
                            <i className="bi bi-funnel-fill" style={{ fontSize: '0.7rem' }} />
                            <select
                                className="dash-lote-select"
                                value={loteFilter === 'todos' ? '' : loteFilter}
                                onChange={e => setParam('lote', e.target.value || null)}
                                aria-label="Lote"
                                disabled={rodeos.length === 0}
                            >
                                <option value="">{rodeosFallo ? 'Lotes sin cargar' : 'Lote: todos'}</option>
                                {rodeos.map(r => (
                                    <option key={r.id} value={r.id}>{r.nombre}</option>
                                ))}
                            </select>
                            {rodeosFallo && (
                                <button className="dash-ver-todas-btn" aria-label="Reintentar cargar los lotes" onClick={() => rodeosQ.refetch()}>Reintentar</button>
                            )}
                        </div>
                    )}
                    {/* Período — visible en Salud y Por lote */}
                    {(activeTab === 'salud' || activeTab === 'ejecutivo') && (
                        <div className="dash-lote-filter">
                            <i className="bi bi-calendar3" style={{ fontSize: '0.7rem' }} />
                            <select
                                className="dash-lote-select"
                                value={periodoDias}
                                onChange={e => setParam('dias', Number(e.target.value) === PERIODO_DEFAULT_DIAS ? null : e.target.value)}
                                aria-label="Período"
                            >
                                {PERIODOS_DIAS.map(d => (
                                    <option key={d} value={d}>Últimos {d} días</option>
                                ))}
                            </select>
                        </div>
                    )}
                    {/* Siempre montado: el lector de pantalla anuncia los cambios de un role="status" que ya existía */}
                    <span
                        className={`dash-actualizado${consultaActiva.isError && !consultaActiva.data ? ' dash-actualizado-vacio' : ''}${sinVivo ? ' dash-tiempo-warning' : ''}`}
                        role="status"
                    >
                        {sinVivo && <><i className="bi bi-wifi-off" aria-hidden /> Sin conexión en vivo · </>}
                        {consultaActiva.dataUpdatedAt > 0 && !consultaActiva.isPlaceholderData
                            && `Actualizado a las ${formatHora(consultaActiva.dataUpdatedAt)}`}
                    </span>
                    <Button
                        variant="vigia-outline"
                        size="sm"
                        className="rounded-pill px-3 py-2 dash-refrescar"
                        // Sin `disabled`: perdería el foco del teclado. Mientras actualiza, otra presión no hace nada.
                        onClick={() => { if (!actualizando) refrescar(); }}
                        aria-busy={actualizando}
                    >
                        {actualizando
                            ? <Spinner animation="border" size="sm" className="me-1 dash-refrescar-spinner" aria-hidden />
                            : <i className="bi bi-arrow-clockwise me-1" />
                        }
                        <span className="dash-refrescar-texto">Refrescar</span>
                    </Button>
                </div>
            </div>

            {/* ── Tab bar ─────────────────────────────────────────────────── */}
            <nav className="dash-tabs" aria-label="Secciones del dashboard">
                <button
                    className={`dash-tab${activeTab === 'mando' ? ' dash-tab-active' : ''}`}
                    onClick={() => setActiveTab('mando')}
                    aria-current={activeTab === 'mando' ? 'page' : undefined}
                    id="dash-tab-mando"
                >
                    <i className="bi bi-lightning-fill me-2" />
                    Hoy
                </button>
                <button
                    className={`dash-tab${activeTab === 'salud' ? ' dash-tab-active' : ''}`}
                    onClick={() => setActiveTab('salud')}
                    aria-current={activeTab === 'salud' ? 'page' : undefined}
                    id="dash-tab-salud"
                >
                    <i className="bi bi-heart-pulse-fill me-2" />
                    Salud <span className="dash-tab-resto">y reproducción</span>
                </button>
                <button
                    className={`dash-tab${activeTab === 'ejecutivo' ? ' dash-tab-active' : ''}`}
                    onClick={() => setActiveTab('ejecutivo')}
                    aria-current={activeTab === 'ejecutivo' ? 'page' : undefined}
                    id="dash-tab-ejecutivo"
                >
                    <i className="bi bi-bar-chart-line-fill me-2" />
                    Por lote <span className="dash-tab-resto">y equipo</span>
                </button>
            </nav>

            <AvisoCarga
                error={consultaActiva.error}
                datosDe={consultaActiva.data ? consultaActiva.dataUpdatedAt : null}
                urlAlertas={urlAlertas}
                reintentando={consultaActiva.isFetching}
                onReintentar={() => consultaActiva.refetch()}
            />

            {/* Detalle de alerta (desde la cola de atención o "Animales a revisar"), igual que en la página de Alertas */}
            {alertaAbierta && (
                <AlertDetailSidebar
                    alerta={alertaAbierta.alerta}
                    alias={alertaAbierta.animal?.alias}
                    mode="fixed"
                    onClose={() => setAlertaAbierta(null)}
                    onActionComplete={refrescar}
                    onOpenIntervencion={() => setIntervencion(alertaAbierta)}
                    siguiente={siguienteDe(alertaAbierta.alerta)}
                />
            )}
            {intervencion && (
                <IntervencionFormPanel
                    alerta={intervencion.alerta}
                    animalName={intervencion.animal?.alias ?? undefined}
                    siguiente={siguienteDe(intervencion.alerta)}
                    mode="fixed"
                    onClose={() => setIntervencion(null)}
                    onSuccess={() => {
                        setIntervencion(null);
                        refrescar();
                    }}
                />
            )}

            {/* ── TAB: Por lote y equipo ───────────────────────────────────── */}
            {activeTab === 'ejecutivo' && (
                <div className={`dash-pestana${claseDatos}`} aria-busy={resumenQ.isPlaceholderData}>
                    <DashboardEsqueleto pestana="ejecutivo" cargando={cargandoResumen} />
                    {ResumenEjecutivoView()}
                </div>
            )}

            {/* ── TAB: Salud y reproducción ─────────────────────────────────── */}
            {activeTab === 'salud' && (
                <div className={`dash-pestana${claseDatos}`} aria-busy={saludQ.isPlaceholderData}>
                    <DashboardEsqueleto pestana="salud" cargando={cargandoSalud} />
                    {SaludReproduccionView()}
                </div>
            )}

            {/* ── TAB: Hoy ──────────────────────────────────────── */}
            {activeTab === 'mando' && <div className="dash-pestana">
            <DashboardEsqueleto pestana="mando" cargando={!cm && !mandoQ.isError} />
            {cm && cm.cobertura.total === 0 && sinAnimales}
            {cm && cm.cobertura.total > 0 && (
                <div className={`dash-mando${claseDatos}`} aria-busy={mandoQ.isPlaceholderData}>
                    {/* ── KPI Chips ──────────────────────────────────────────────── */}

                    <div className="dash-kpi-row" ref={indicadoresRef}>
                        {/* Alertas pendientes */}
                        <div className="dash-kpi-chip dash-kpi-ancho" data-clave="alertas" data-valor={cm.alertasPendientes.total}>
                            <div className="dash-kpi-chip-label">
                                Alertas pendientes
                            </div>
                            {cm.alertasPendientes.total > 0
                                ? <Link className="dash-kpi-chip-val dash-indicador" to={urlAlertas} title="Ver alertas pendientes">{cm.alertasPendientes.total}</Link>
                                : <span className="dash-kpi-chip-val">{cm.alertasPendientes.total}</span>}
                            <div className="dash-kpi-chip-sub">
                                {[
                                    ...pendientesPorTipo.slice(0, 3).map(([n, tipo]) => `${n} ${tipo}`),
                                    ...(pendientesResto > 0 ? [`${pendientesResto} más`] : []),
                                ].join(' · ') || 'nada para atender'}
                            </div>
                        </div>

                        {/* Ventanas abiertas */}
                        <div className="dash-kpi-chip" data-clave="ventanas" data-valor={cm.ventanasAbiertas.total}>
                            <div className="dash-kpi-chip-label">
                                Ventanas abiertas
                            </div>
                            {cm.ventanasAbiertas.total > 0 ? (
                                <a
                                    className="dash-kpi-chip-val dash-indicador"
                                    href="#dash-ventanas"
                                    title="Ver las ventanas de inseminación"
                                    onClick={e => {
                                        // Sin tocar la URL: Atrás no tiene que pasar por acá
                                        e.preventDefault();
                                        setVerTodasVentanas(true);
                                        const card = document.getElementById('dash-ventanas');
                                        card?.scrollIntoView({ block: 'start' });
                                        card?.focus({ preventScroll: true });
                                    }}
                                >
                                    {cm.ventanasAbiertas.total}
                                </a>
                            ) : <span className="dash-kpi-chip-val">0</span>}
                            <div className="dash-kpi-chip-sub">{cm.ventanasAbiertas.porVencer > 0
                                ? `${cm.ventanasAbiertas.porVencer} por vencer en menos de ${cm.umbrales.horasVentanaPorVencer} h`
                                : 'sin urgencia inmediata'}</div>
                        </div>

                        {/* Bajo observación */}
                        <div className="dash-kpi-chip" data-clave="observacion" data-valor={cm.bajoObservacion.total}>
                            <div className="dash-kpi-chip-label">
                                Bajo observación
                            </div>
                            <Indicador className="dash-kpi-chip-val" ids={cm.bajoObservacion.ids} motivo="Enfermos o en observación">{cm.bajoObservacion.total}</Indicador>
                            <div className="dash-kpi-chip-sub">{cm.bajoObservacion.total === 0 ? 'ninguno registrado'
                                : cm.bajoObservacion.enfermos === 0 ? 'ningún enfermo'
                                    : `${cm.bajoObservacion.enfermos} ${cm.bajoObservacion.enfermos === 1 ? 'enfermo' : 'enfermos'}`}</div>
                        </div>

                        {/* Caravanas funcionando */}
                        <div className={`dash-kpi-chip dash-kpi-ancho${caravanasARevisar.length > 0 ? ' dash-kpi-revisar' : ''}`} data-clave="caravanas" data-valor={cm.cobertura.porcentaje}>
                            <div className="dash-kpi-chip-label">
                                Caravanas funcionando
                            </div>
                            <div className="dash-kpi-chip-val">{cm.cobertura.porcentaje}%</div>
                            <div className="dash-kpi-chip-sub dash-kpi-problemas">
                                {caravanasARevisar.length > 1 ? (
                                    <details>
                                        <summary>
                                            {caravanasARevisar.reduce((suma, p) => suma + p.n, 0)} para revisar
                                            <i className="bi bi-chevron-down dash-plegable-flecha" aria-hidden />
                                        </summary>
                                        {problemasCobertura.map(enlaceCobertura)}
                                    </details>
                                ) : problemasCobertura.map(enlaceCobertura)}
                                {problemasCobertura.length === 0 && 'todas las caravanas funcionan bien'}
                            </div>
                        </div>
                    </div>

                    {/* ── Main grid: izquierda + derecha ──────────────────────────── */}
                    <div className="dash-main-grid">

                        {/* ── COLUMNA IZQUIERDA ─────────────────────────────────── */}
                        <div className="dash-left-col">

                            {/* ── Idea 1: Cola de atención ─────────────────────── */}
                            <div className={`dash-card dash-cola-card${seleccion ? ' dash-cola-eligiendo' : ''}`}>
                                <div className="dash-card-header">
                                    <h2 className="dash-card-title">
                                        <i className="bi bi-list-task" />
                                        Cola de atención
                                    </h2>
                                    <Ayuda>Primero los celos que cierran antes, después las salidas de perímetro y el resto por severidad.</Ayuda>
                                    <div className="dash-cola-acciones">
                                        {!seleccion && pendientesEnCola > 1 && (
                                            <button
                                                type="button"
                                                className="dash-ver-todas-btn"
                                                ref={boton => { if (boton && volverAElegir.current) { volverAElegir.current = false; boton.focus(); } }}
                                                onClick={() => setSeleccion([])}
                                            >Elegir varias</button>
                                        )}
                                        <button className="dash-ver-todas-btn" onClick={() => navigate(urlAlertas)}>
                                            Ver todas ({cm.alertasPendientes.total}) <i className="bi bi-arrow-right" />
                                        </button>
                                    </div>
                                </div>

                                {cm.cola.length === 0 ? (
                                    <p className="dash-no-items">
                                        <i className="bi bi-check-circle-fill" />
                                        {cm.cobertura.ok === cm.cobertura.total
                                            ? `Sin alertas pendientes en los ${cm.cobertura.total} animales monitoreados`
                                            : `Sin alertas pendientes · ${cm.cobertura.ok} de ${cm.cobertura.total} animales con monitoreo completo`}
                                    </p>
                                ) : (
                                    <>
                                        {seleccion && (
                                            <div className="dash-cola-masiva" role="group" aria-label="Alertas elegidas">
                                                <span role="status">
                                                    {elegidas.length === 0 ? 'Elegí alertas del mismo tipo'
                                                        : elegidas.length === 1 ? '1 elegida' : `${elegidas.length} elegidas`}
                                                </span>
                                                <Button variant="vigia-outline" size="sm" className="rounded-pill px-3" autoFocus aria-disabled={resolviendo} onClick={dejarDeElegir}>Cancelar</Button>
                                                <Button variant="vigia-outline" size="sm" className="rounded-pill px-3" aria-disabled={resolviendo} disabled={elegidas.length === 0} onClick={() => resolverElegidas('DESCARTADA')}>Descartar</Button>
                                                <Button variant="vigia" size="sm" className="rounded-pill px-3" aria-disabled={resolviendo} disabled={elegidas.length === 0} onClick={() => resolverElegidas('CONFIRMADA')}>
                                                    {resolviendo && <Spinner size="sm" className="me-1" aria-hidden />}Confirmar
                                                </Button>
                                            </div>
                                        )}
                                        <div className="dash-cola-header-row" aria-hidden>
                                            <span>Severidad</span>
                                            <span>Animal</span>
                                            <span>Tipo</span>
                                            <span>Tiempo</span>
                                            <span />
                                        </div>
                                        <ul className="dash-cola-lista" ref={colaRef}>
                                            {cm.cola.map(({ alerta, animal, ventana }) => {
                                                const fila = describirFila({ alerta, ventana }, cm.umbrales, cm.recibidoEn, ahora, rol);
                                                const nombre = nombreAnimal(animal) + yMas(alerta);
                                                return (
                                                    <li key={alerta.id} className="dash-cola-row" data-clave={alerta.id} data-valor={alerta.estado}>
                                                        <span className="dash-cola-sev">
                                                            {alerta.severidad && <SeveridadBadge severidad={alerta.severidad} size="sm" />}
                                                        </span>
                                                        {animal
                                                            ? <span className="dash-cola-nombre"><Link to={`/animales/${animal.id}`}>{nombreAnimal(animal)}</Link>{yMas(alerta)}</span>
                                                            : <span className="dash-cola-nombre">{nombre}</span>}
                                                        {fila.aviso && <span className="dash-cola-aviso">{fila.aviso}</span>}
                                                        <span className="dash-tipo-chip">{fila.tipo}</span>
                                                        <span className={`dash-cola-tiempo dash-tiempo-${fila.nivel}`}>{fila.tiempo}</span>
                                                        {seleccion ? (
                                                            <label className="dash-cola-btn dash-cola-elegir">
                                                                <input
                                                                    type="checkbox"
                                                                    className="form-check-input"
                                                                    aria-label={`Elegir: ${nombre}, ${fila.tipo.toLowerCase()}`}
                                                                    checked={seleccion.includes(alerta.id)}
                                                                    disabled={resolviendo || !sePuedeElegir(alerta)}
                                                                    onChange={e => setSeleccion(e.target.checked
                                                                        ? [...seleccion, alerta.id] : seleccion.filter(x => x !== alerta.id))}
                                                                />
                                                            </label>
                                                        ) : (
                                                            <Button
                                                                variant={fila.destacar ? 'vigia' : 'vigia-outline'}
                                                                size="sm"
                                                                className="dash-cola-btn rounded-pill"
                                                                aria-label={fila.boton === 'Cargar' ? `Cargar inseminación: ${nombre}` : `${fila.boton}: ${nombre}, ${fila.tipo.toLowerCase()}`}
                                                                onClick={() => atender({ alerta, animal })}
                                                            >
                                                                {fila.boton}
                                                            </Button>
                                                        )}
                                                    </li>
                                                );
                                            })}
                                        </ul>
                                        {cm.alertasPendientes.total > pendientesEnCola && (
                                            <p className="dash-cola-pie">Mostrando {pendientesEnCola} de {cm.alertasPendientes.total} alertas pendientes</p>
                                        )}
                                    </>
                                )}
                            </div>
                        </div>

                        {/* ── COLUMNA DERECHA ───────────────────────────────────── */}
                        <div className="dash-right-col">

                            {/* ── Idea 2: Ventanas de inseminación ─────────────── */}
                            <div className="dash-card" id="dash-ventanas" tabIndex={-1}>
                                <div className="dash-card-header">
                                    <h2 className="dash-card-title">
                                        <i className="bi bi-clock-history" />
                                        Ventanas de inseminación
                                    </h2>
                                    <span className="dash-card-tag">
                                        Perdidas en 30 días: {cm.ventanasAbiertas.perdidasUltimos30Dias} <Ayuda>{AYUDA_VENTANAS_PERDIDAS}</Ayuda>
                                    </span>
                                </div>

                                {!proxima ? (
                                    <p className="dash-no-items">
                                        <i className="bi bi-check-circle-fill" />
                                        Sin ventanas activas
                                    </p>
                                ) : (
                                    <>
                                        {!verTodasVentanas && (
                                            <>
                                                <h3 className="dash-salud-revisar-seclabel">Próxima en {proxima.v.ventana.estado === 'FUTURA' ? 'abrir' : 'cerrar'}</h3>
                                                {/* El botón está en la cola; si la cola no la trae, va acá */}
                                                {filaVentana(proxima.v, proxima.grupo === 'Falta inseminar', !cm.cola.some(c => c.alerta.id === proxima.v.alerta.id))}
                                            </>
                                        )}
                                        {verTodasVentanas && filasVentanas.map(({ v, grupo }, i) => (
                                            <Fragment key={v.alerta.id}>
                                                {grupo && grupo !== filasVentanas[i - 1]?.grupo && (
                                                    <h3 className={`dash-salud-revisar-seclabel${i > 0 ? ' dash-ventanas-grupo' : ''}`}>{grupo}</h3>
                                                )}
                                                {filaVentana(v, grupo === 'Falta inseminar')}
                                            </Fragment>
                                        ))}
                                        {filasVentanas.length > 1 && (
                                            <button type="button" className="dash-ver-todas-btn" aria-expanded={verTodasVentanas} onClick={() => setVerTodasVentanas(v => !v)}>
                                                {verTodasVentanas ? 'Ver menos' : `Ver las ${filasVentanas.length} ventanas`}
                                            </button>
                                        )}
                                    </>
                                )}
                            </div>

                            {/* ── Idea 5: Mapa ──────────────────────────────── */}
                            <div className="dash-card">
                                <div className="dash-card-header">
                                    <h2 className="dash-card-title">
                                        <i className="bi bi-map-fill" />
                                        Última posición
                                    </h2>
                                    <button className="dash-ver-todas-btn" onClick={() => navigate('/mapa')}>
                                        Expandir <i className="bi bi-box-arrow-up-right" />
                                    </button>
                                </div>

                                {!mapaListo ? (
                                    mapaQ.isError || animalesQ.isError
                                        ? <p className="dash-no-items">
                                            No se pudieron cargar las posiciones
                                            <button className="dash-ver-todas-btn" onClick={() => { mapaQ.refetch(); if (animalesQ.isError) animalesQ.refetch(); }}>Reintentar</button>
                                        </p>
                                        : <PageSpinner size="sm" className="p-3" />
                                ) : !conMapa ? (
                                    <p className="dash-no-items">Sin posiciones recibidas</p>
                                ) : (
                                    <div className="dash-map-wrap" onClick={() => navigate('/mapa')}>
                                        {animalesMapa.length === 0 && (
                                            <div className="dash-map-vacio">Sin posiciones recibidas</div>
                                        )}
                                        <MapContainer
                                            // Con posiciones, MapFitter lo encuadra; sin ellas queda centrado en el establecimiento. Con otro establecimiento se crea de nuevo.
                                            key={id}
                                            center={[establecimiento?.latitud ?? 0, establecimiento?.longitud ?? 0]}
                                            zoom={12}
                                            style={{ height: '100%', width: '100%' }}
                                            zoomControl={false}
                                            attributionControl={false}
                                            dragging={false}
                                            scrollWheelZoom={false}
                                            doubleClickZoom={false}
                                            touchZoom={false}
                                            keyboard={false}
                                        >
                                            <TileLayer
                                                url="https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"
                                            />
                                            {/* La clave los dibuja de nuevo con cada carga: el orden es el que deja las alertas arriba */}
                                            <Fragment key={`${mapaQ.dataUpdatedAt}-${loteFilter}`}>
                                                {puntosMapa.flatMap(({ estado, color, radio, animales }) => animales.map(a => (
                                                    <CircleMarker
                                                        key={a.id}
                                                        center={[a.latitud!, a.longitud!]}
                                                        radius={radio}
                                                        className={`dash-map-punto-${estado}`}
                                                        pathOptions={{ color: '#fff', weight: 2, fillColor: color, fillOpacity: 1 }}
                                                        interactive={false}
                                                    />
                                                )))}
                                            </Fragment>
                                            <MapFitter animales={animalesMapa} />
                                        </MapContainer>
                                    </div>
                                )}
                                {conMapa && (
                                    <>
                                        {/* Obligatorio por los términos de Esri: a la vista y al pie del mapa */}
                                        <p className="dash-map-credito">
                                            Powered by Esri. Fuentes: Esri, i-cubed, USDA, USGS, AEX, GeoEye, Getmapping, Aerogrid, IGN, IGP, UPR-EGP y la comunidad de usuarios de GIS.
                                        </p>
                                        {puntosMapa.length > 0 && (
                                            <div className="dash-map-leyenda">
                                                {puntosMapa.map(({ estado, label, color, animales }) => (
                                                    <span key={estado}><span className="dash-dot" style={{ background: color }} />{label} <strong>{animales.length}</strong></span>
                                                ))}
                                            </div>
                                        )}
                                    </>
                                )}
                            </div>
                        </div>
                    </div>

                </div>
            )}
            </div>}

        </div>
    );
}
