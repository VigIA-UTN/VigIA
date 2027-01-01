import { useState, useEffect, useCallback, useRef } from 'react';
import { useSearchParams } from 'react-router-dom';
import { Container, Alert, Form, Button } from 'react-bootstrap';
import { getAlertas, esAnestro, aplicarAlertaEnLista, combinarAlerta, identificadorAnimal, type AlertaResponse } from '../api/alertaApi';
import { getRodeoLotes } from '../api/rodeoLotesApi';
import { useEstablecimientoStore } from '../store/establecimientoStore';
import { useAlertasStream } from '../hooks/useAlertasStream';
import AlertDetailSidebar from '../components/AlertDetailSidebar';
import DatoDesactualizadoBadge from '../components/DatoDesactualizadoBadge';
import IntervencionFormPanel from '../components/IntervencionFormPanel';
import PageSpinner from '../components/ui/PageSpinner';
import SeveridadBadge from '../components/ui/SeveridadBadge';
import SortableTh from '../components/ui/SortableTh';
import TableMessage from '../components/ui/TableMessage';
import { useSort } from '../components/ui/useSort';
import { mensajeDeError } from '../utils/errores';
import { formatDateTime } from '../utils/fechas';
import './AnimalesPage.css'; // For common vigia styles
import './AlertasPage.css';

function getEstadoClass(estado: string) {
    if (estado === 'CONFIRMADA') return 'estado-confirmada';
    if (estado === 'DESCARTADA') return 'estado-descartada';
    return 'estado-pendiente';
}

export default function AlertasPage() {
    const selectedId = useEstablecimientoStore((s) => s.selectedId);

    const [alertas, setAlertas] = useState<AlertaResponse[]>([]);
    const [loading, setLoading] = useState(true);
    const [error, setError] = useState<string | null>(null);

    // Filters
    const [filtroEstado, setFiltroEstado] = useState<string>('PENDIENTE');
    const [filtroSeveridad, setFiltroSeveridad] = useState<string>('');

    // Lote que llega desde el dashboard (?lote=<id>). Vale solo para el establecimiento con el que se abrió la página.
    const [searchParams, setSearchParams] = useSearchParams();
    const setParam = useCallback((nombre: string, valor: string | null, opciones?: { replace: boolean }) =>
        setSearchParams(prev => {
            if (valor) prev.set(nombre, valor); else prev.delete(nombre);
            return prev;
        }, opciones), [setSearchParams]);
    // El tipo también puede llegar en la URL ("Ver N más en Alertas" abre solo las de salud).
    const tipoParam = searchParams.get('tipo') ?? '';
    const filtroTipo = ['CELO', 'SALUD', 'GEOESPACIAL'].includes(tipoParam) ? tipoParam : '';
    const loteParam = Number(searchParams.get('lote')) || null;
    const [estDelLote, setEstDelLote] = useState(selectedId);
    if (estDelLote === null && selectedId !== null) setEstDelLote(selectedId);
    const lote = selectedId === estDelLote ? loteParam : null;
    const [nombreLote, setNombreLote] = useState<string | null>(null);

    useEffect(() => {
        if (loteParam && !lote) setParam('lote', null, { replace: true });
    }, [loteParam, lote, setParam]);

    useEffect(() => {
        if (!lote || !selectedId) return;
        // Sin el nombre, el filtro muestra el número de lote.
        getRodeoLotes(selectedId).then(ls => setNombreLote(ls.find(l => l.id === lote)?.nombre ?? null)).catch(() => {});
    }, [lote, selectedId]);

    // Sidebar overlay
    const [selectedAlerta, setSelectedAlerta] = useState<AlertaResponse | null>(null);
    const [isIntervencionOpen, setIsIntervencionOpen] = useState(false);
    const [intervencionAlerta, setIntervencionAlerta] = useState<AlertaResponse | null>(null);

    const fetchAlertas = useCallback(async () => {
        if (!selectedId) return;
        setLoading(true);
        setError(null);
        try {
            const data = await getAlertas(
                selectedId,
                filtroTipo || undefined,
                filtroSeveridad || undefined,
                filtroEstado || undefined,
                lote ?? undefined
            );
            setAlertas(data);
        } catch (err) {
            setError(mensajeDeError(err, 'Error al cargar las alertas.'));
        } finally {
            setLoading(false);
        }
    }, [selectedId, filtroTipo, filtroSeveridad, filtroEstado, lote]);

    // Refetch when filters change
    useEffect(() => {
        // eslint-disable-next-line react-hooks/set-state-in-effect
        fetchAlertas();
    }, [fetchAlertas]);

    const recarga = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);
    useEffect(() => () => clearTimeout(recarga.current), [fetchAlertas]);

    // Alertas en tiempo real sobre la conexión SSE compartida: cambiar filtros no la reabre.
    useAlertasStream(selectedId, (newAlerta) => {
        const filtros = { tipo: filtroTipo, severidad: filtroSeveridad, estado: filtroEstado };
        if (lote && !alertas.some((a) => a.id === newAlerta.id)) {
            // El evento no dice el lote: se recarga la lista, una sola vez si llegan varias juntas
            clearTimeout(recarga.current);
            recarga.current = setTimeout(fetchAlertas, 1000);
        } else {
            // Reemplaza (sin perder campos que el evento no trae), saca si dejó de cumplir los filtros o agrega
            setAlertas((prev) => aplicarAlertaEnLista(prev, newAlerta, filtros));
        }
        // El detalle abierto sigue a la alerta (animales que se suman o vuelven)
        setSelectedAlerta((prev) => (prev?.id === newAlerta.id ? combinarAlerta(prev, newAlerta) : prev));
    // El replay del backend solo trae alertas nuevas: al reconectar se recarga la lista para no
    // perder los cambios de estado y los animales que se sumaron mientras estuvo cortado.
    }, fetchAlertas);

    const handleActionComplete = (alertaId: number, nuevoEstado: 'CONFIRMADA' | 'DESCARTADA') => {
        setAlertas((prev) => {
            // If the filter is PENDIENTE, remove it from the list when resolved
            if (filtroEstado === 'PENDIENTE') {
                return prev.filter((a) => a.id !== alertaId);
            }
            // Otherwise just update its state
            return prev.map((a) => (a.id === alertaId ? { ...a, estado: nuevoEstado } : a));
        });
    };

    // Sin orden elegido queda el del backend: severidad DESC
    const { ordenadas, orden } = useSort(alertas);

    return (
        <>
            <div className="vigia-page-container">
                <Container>
                    <div className="vigia-page-header alertas-header gap-3">
                        <div className="d-flex align-items-center gap-2">
                            <h2 className="vigia-page-title">Histórico de Alertas</h2>
                        </div>
                        <div className="d-flex align-items-center gap-2 flex-shrink-0">
                            {/* text-nowrap: en mobile el título apretaba el botón y "Refrescar" partía en 2 líneas */}
                            <Button variant="vigia" className="text-nowrap" onClick={fetchAlertas} title="Actualizar">
                                <i className="bi bi-arrow-clockwise" /> Refrescar
                            </Button>
                        </div>
                    </div>

                    <div className="alertas-filtros">
                        <div>
                            <Form.Label className="text-muted fw-semibold small mb-1">Estado</Form.Label>
                            <Form.Select 
                                value={filtroEstado} 
                                onChange={(e) => setFiltroEstado(e.target.value)}
                                style={{ borderColor: '#CBD5E0' }}
                            >
                                <option value="">Todos los estados</option>
                                <option value="PENDIENTE">Pendientes</option>
                                <option value="CONFIRMADA">Confirmadas</option>
                                <option value="DESCARTADA">Descartadas</option>
                            </Form.Select>
                        </div>
                        <div>
                            <Form.Label className="text-muted fw-semibold small mb-1">Tipo</Form.Label>
                            <Form.Select 
                                value={filtroTipo} 
                                onChange={(e) => setParam('tipo', e.target.value)}
                                style={{ borderColor: '#CBD5E0' }}
                            >
                                <option value="">Todos los tipos</option>
                                <option value="CELO">Celo</option>
                                <option value="SALUD">Salud</option>
                                <option value="GEOESPACIAL">Geoespacial</option>
                            </Form.Select>
                        </div>
                        <div>
                            <Form.Label className="text-muted fw-semibold small mb-1">Severidad</Form.Label>
                            <Form.Select 
                                value={filtroSeveridad} 
                                onChange={(e) => setFiltroSeveridad(e.target.value)}
                                style={{ borderColor: '#CBD5E0' }}
                            >
                                <option value="">Todas las severidades</option>
                                <option value="ALTA">Alta</option>
                                <option value="MEDIA">Media</option>
                                <option value="BAJA">Baja</option>
                            </Form.Select>
                        </div>
                    </div>

                    {lote && (
                        <Button
                            variant="vigia-outline"
                            size="sm"
                            className="mb-3"
                            onClick={() => setParam('lote', null)}
                            title="Quitar filtro de lote"
                        >
                            Lote: {nombreLote ?? `#${lote}`}
                            <i className="bi bi-x-lg ms-1" aria-hidden />
                        </Button>
                    )}

                    {error && <Alert variant="danger" className="mt-3">{error}</Alert>}

                    {loading && alertas.length === 0 ? (
                        <PageSpinner />
                    ) : (
                        <div className="vigia-table-wrapper">
                            <table className="vigia-table alerta-row">
                                <thead>
                                    <tr>
                                        <SortableTh campo="animalId" orden={orden}>Animal</SortableTh>
                                        <SortableTh campo="tipo" orden={orden}>Tipo</SortableTh>
                                        <SortableTh campo="severidad" orden={orden} className="text-center">Severidad</SortableTh>
                                        <SortableTh campo="tsGeneracion" orden={orden}>Fecha</SortableTh>
                                        <SortableTh campo="estado" orden={orden} className="text-center">Estado</SortableTh>
                                        <th className="text-center">Acciones</th>
                                    </tr>
                                </thead>
                                <tbody>
                                    {ordenadas.length === 0 ? (
                                        <TableMessage colSpan={6}>No se encontraron alertas que coincidan con los filtros.</TableMessage>
                                    ) : (
                                        ordenadas.map((a) => {
                                            // Fallback gravedad to severidad mapping just in case backend still sends gravedad
                                            const sev = a.severidad ?? (a.gravedad as 'ALTA' | 'MEDIA' | 'BAJA') ?? (a.tipo === 'CELO' ? 'MEDIA' : 'ALTA');
                                            const tipoLower = esAnestro(a) ? 'anestro' : (a.tipo || 'CELO').toLowerCase();
                                            // Aislamiento: todos sus animales, no solo el principal (las demás alertas no traen lista)
                                            const aislados = a.animalesAislados ?? [];
                                            const numero = `#${aislados[0]?.identificador ?? identificadorAnimal(a)}`;
                                            const alias = aislados[0] ? aislados[0].alias : a.animalAlias;
                                            
                                            return (
                                                <tr key={a.id}>
                                                    <td className="fw-medium">
                                                        {aislados.length > 1 ? `${aislados.length} animales` : alias || numero}
                                                        {aislados.length <= 1 && alias && <small className="d-block text-muted fw-normal">{numero}</small>}
                                                    </td>
                                                    <td>
                                                        <div className="d-flex align-items-center gap-2 flex-wrap">
                                                            <span className={`tipo-badge tipo-${tipoLower}`}>{esAnestro(a) ? 'ANESTRO' : (a.tipo || 'CELO').replace(/_/g, ' ')}</span>
                                                            <DatoDesactualizadoBadge alerta={a} />
                                                        </div>
                                                    </td>
                                                    <td className="text-center">
                                                        <SeveridadBadge severidad={sev} pill />
                                                    </td>
                                                    <td>{formatDateTime(a.tsGeneracion)}</td>
                                                    <td className="text-center">
                                                        <span className={`estado-alerta-badge ${getEstadoClass(a.estado)}`}>
                                                            {a.estado}
                                                        </span>
                                                    </td>
                                                    <td className="text-center">
                                                        <Button
                                                            variant="vigia-outline"
                                                            size="sm"
                                                            onClick={() => setSelectedAlerta(a)}
                                                        >
                                                            <i className="bi bi-eye"></i> Ver Detalle
                                                        </Button>
                                                    </td>
                                                </tr>
                                            );
                                        })
                                    )}
                                </tbody>
                            </table>
                        </div>
                    )}
                </Container>
            </div>

            {/* Alert detail overlay */}
            {selectedAlerta && (
                <AlertDetailSidebar
                    alerta={selectedAlerta}
                    mode="fixed"
                    onClose={() => setSelectedAlerta(null)}
                    onActionComplete={handleActionComplete}
                    onOpenIntervencion={() => {
                        setIntervencionAlerta(selectedAlerta);
                        setIsIntervencionOpen(true);
                    }}
                />
            )}

            {isIntervencionOpen && intervencionAlerta && (
                <IntervencionFormPanel
                    alerta={intervencionAlerta}
                    mode="fixed"
                    onClose={() => setIsIntervencionOpen(false)}
                    onSuccess={() => {
                        setIsIntervencionOpen(false);
                        fetchAlertas();
                    }}
                />
            )}
        </>
    );
}
