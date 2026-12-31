import { useState, useEffect } from 'react';
import { Container, Spinner, Alert, Button, Form, Badge } from 'react-bootstrap';
import { getEmpleados, removerEmpleado } from '../api/usuariosApi';
import type { UsuarioResponse } from '../api/usuariosApi';
import { useAuthStore } from '../store/authStore';
import type { EstablecimientoResponse } from '../api/establecimientosApi';
import EstablecimientoPersonalNav from '../components/EstablecimientoPersonalNav';
import PageSpinner from '../components/ui/PageSpinner';
import SortableTh from '../components/ui/SortableTh';
import TableMessage from '../components/ui/TableMessage';
import { useSort } from '../components/ui/useSort';
import { showAlert, showConfirm } from '../store/dialogStore';
import { mensajeDeError } from '../utils/errores';
import './EmpleadosPage.css';

export default function EmpleadosPage({ establecimiento }: { establecimiento: EstablecimientoResponse }) {
    const establecimientoId = establecimiento.id;
    const emailLogueado = useAuthStore((s) => s.email);
    const [empleados, setEmpleados] = useState<UsuarioResponse[]>([]);
    const [loading, setLoading] = useState(true);
    const [error, setError] = useState<string | null>(null);
    const [togglingId, setTogglingId] = useState<number | null>(null);

    const [searchTerm, setSearchTerm] = useState('');
    const [roleFilter, setRoleFilter] = useState('');

    useEffect(() => {
        const fetchUsuarios = async () => {
            try {
                setLoading(true);
                setError(null);
                const data = await getEmpleados(establecimientoId);
                setEmpleados(data);
            } catch (err) {
                setError(mensajeDeError(err, 'Error al cargar empleados'));
            } finally {
                setLoading(false);
            }
        };

        fetchUsuarios();
    }, [establecimientoId]);

    const handleRemoverEmpleado = async (id: number) => {
        const confirmado = await showConfirm('¿Estás seguro de que querés quitar a este empleado del establecimiento?', {
            title: 'Quitar empleado',
            confirmText: 'Sí, quitar',
            danger: true,
        });
        if (!confirmado) {
            return;
        }

        try {
            setTogglingId(id);
            await removerEmpleado(id, establecimientoId);
            setEmpleados(prev => prev.filter(e => e.id !== id));
        } catch (err) {
            showAlert(mensajeDeError(err, 'Error al remover el empleado'), { variant: 'error' });
        } finally {
            setTogglingId(null);
        }
    };

    const filteredEmpleados = empleados.filter(e => {
        const matchesSearch = searchTerm === '' ||
            `${e.nombre} ${e.apellido}`.toLowerCase().includes(searchTerm.toLowerCase()) ||
            e.email.toLowerCase().includes(searchTerm.toLowerCase());

        const matchesRole = roleFilter === '' || e.rol === roleFilter;

        return matchesSearch && matchesRole;
    });

    const { ordenadas, orden } = useSort(filteredEmpleados, { nombre: u => `${u.nombre} ${u.apellido}` });

    return (
        <div className="vigia-page-container">
            <Container>
                <EstablecimientoPersonalNav establecimiento={establecimiento} />
                <div className="vigia-page-header">
                    <h2 className="vigia-page-title">Empleados</h2>
                </div>
                <div className="empleados-filtros d-flex flex-column flex-md-row justify-content-between mb-4 gap-3">
                    <Form.Control
                        type="text"
                        placeholder="Buscar por nombre o email..."
                        value={searchTerm}
                        onChange={(e) => setSearchTerm(e.target.value)}
                    />
                    <Form.Select
                        value={roleFilter}
                        onChange={(e) => setRoleFilter(e.target.value)}
                    >
                        <option value="">Todos los roles</option>
                        <option value="PRODUCTOR">Productor</option>
                        <option value="VETERINARIO">Veterinario</option>
                        <option value="CAMPERO">Campero</option>
                    </Form.Select>
                </div>

                {error && <Alert variant="danger">{error}</Alert>}

                {loading ? (
                    <PageSpinner />
                ) : (
                    <div className="vigia-table-wrapper">
                        <table className="vigia-table empleados-table">
                            <thead>
                                <tr>
                                    <SortableTh campo="nombre" orden={orden}>Nombre Completo</SortableTh>
                                    <SortableTh campo="email" orden={orden}>Email</SortableTh>
                                    <SortableTh campo="rol" orden={orden}>Rol</SortableTh>
                                    <th>Acciones</th>
                                </tr>
                            </thead>
                            <tbody>
                                {ordenadas.length === 0 ? (
                                    <TableMessage colSpan={4}>No se encontraron empleados que coincidan con la búsqueda.</TableMessage>
                                ) : (
                                    ordenadas.map((u) => (
                                        <tr key={u.id}>
                                            <td className="fw-medium text-dark">
                                                {u.nombre} {u.apellido}
                                                {u.email === emailLogueado && <Badge bg="secondary" className="ms-2 fw-normal">Vos</Badge>}
                                            </td>
                                            <td>
                                                <a href={`mailto:${u.email}`} className="text-decoration-none text-muted">
                                                    {u.email}
                                                </a>
                                            </td>
                                            <td>{u.rol}</td>
                                            <td>
                                                {/* A los productores solo los da de baja el administrador. */}
                                                {u.rol === 'PRODUCTOR' ? (
                                                    <span className="text-muted" title="Los productores los gestiona el administrador">—</span>
                                                ) : (
                                                    <Button
                                                        variant="outline-danger"
                                                        size="sm"
                                                        className="border-0 fw-semibold"
                                                        onClick={() => handleRemoverEmpleado(u.id)}
                                                        disabled={togglingId === u.id}
                                                    >
                                                        {togglingId === u.id ? (
                                                            <Spinner as="span" animation="border" size="sm" role="status" aria-hidden="true" />
                                                        ) : (
                                                            'Quitar'
                                                        )}
                                                    </Button>
                                                )}
                                            </td>
                                        </tr>
                                    ))
                                )}
                            </tbody>
                        </table>
                    </div>
                )}
            </Container>
        </div>
    );
}
