import { useState, useEffect } from 'react';
import { Container, Button, Modal, Form, Spinner, Alert } from 'react-bootstrap';
import { useForm, type Resolver } from 'react-hook-form';
import { z } from 'zod';
import { zodResolver } from '@hookform/resolvers/zod';
import {
  getInvitacionesProductor,
  getInvitacionesEmpleado,
  crearInvitacionProductor,
  crearInvitacionEmpleado,
  eliminarInvitacionRequest,
} from '../api/invitacionesApi';
import type { InvitacionResponse } from '../api/invitacionesApi';
import type { EstablecimientoResponse } from '../api/establecimientosApi';
import EstablecimientoPersonalNav from '../components/EstablecimientoPersonalNav';
import EstadoBadge from '../components/ui/EstadoBadge';
import PageSpinner from '../components/ui/PageSpinner';
import SortableTh from '../components/ui/SortableTh';
import TableMessage from '../components/ui/TableMessage';
import VigiaModal from '../components/ui/VigiaModal';
import { useSort } from '../components/ui/useSort';
import { showConfirm } from '../store/dialogStore';
import { mensajeDeError } from '../utils/errores';
import './InvitacionesPage.css';

type Tipo = 'productor' | 'empleado';

const schemaProductor = z.object({
  email: z.string().email('Debe ser un email válido'),
});

const schemaEmpleado = schemaProductor.extend({
  rol: z.enum(['VETERINARIO', 'CAMPERO'], { message: 'Debe ser un rol válido' }),
});

// Un productor se invita sin rol: su esquema no lo pide ni lo manda.
type FormData = z.infer<typeof schemaProductor> & Partial<z.infer<typeof schemaEmpleado>>;

const TEXTOS = {
  productor: { titulo: 'Productores Invitados', modal: 'Invitar Productor', email: 'Email del Productor', enviar: 'Invitar' },
  empleado: { titulo: 'Personal Invitado', modal: 'Nuevo Empleado', email: 'Email del Empleado', enviar: 'Generar Invitación' },
};

const TONO_ESTADO: Record<string, 'ambar' | 'verde' | 'rojo'> = {
  PENDIENTE: 'ambar',
  USADA: 'verde',
  EXPIRADA: 'rojo',
};

// La API devuelve las invitaciones a productores de todos los establecimientos.
const getInvitacionesDe = async (tipo: Tipo, establecimientoId: number) =>
  tipo === 'empleado'
    ? getInvitacionesEmpleado(establecimientoId)
    : (await getInvitacionesProductor()).filter(inv => inv.establecimientoId === establecimientoId);

interface Props {
  establecimiento: EstablecimientoResponse;
  tipo: Tipo;
}

export default function InvitacionesPage({ establecimiento, tipo }: Props) {
  const textos = TEXTOS[tipo];
  const establecimientoId = establecimiento.id;
  const [invitaciones, setInvitaciones] = useState<InvitacionResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [successMsg, setSuccessMsg] = useState<string | null>(null);
  const [deletingId, setDeletingId] = useState<number | null>(null);
  const [showModal, setShowModal] = useState(false);

  const [emailFilter, setEmailFilter] = useState('');
  const [estadoFilter, setEstadoFilter] = useState('');

  const filteredInvitaciones = invitaciones.filter(inv => {
    const matchesEmail = emailFilter === '' || inv.emailDestino.toLowerCase().includes(emailFilter.toLowerCase());
    const matchesEstado = estadoFilter === '' || inv.estado === estadoFilter;
    return matchesEmail && matchesEstado;
  });
  const { ordenadas, orden } = useSort(filteredInvitaciones);

  const { register, handleSubmit, reset, formState: { errors } } = useForm<FormData>({
    resolver: tipo === 'empleado' ? zodResolver(schemaEmpleado) as Resolver<FormData> : zodResolver(schemaProductor),
  });

  useEffect(() => {
    const load = async () => {
      try {
        setLoading(true);
        setInvitaciones(await getInvitacionesDe(tipo, establecimientoId));
      } catch (err) {
        setError(mensajeDeError(err, 'Error al cargar datos'));
      } finally {
        setLoading(false);
      }
    };
    load();
  }, [tipo, establecimientoId]);

  const onSubmit = async (data: FormData) => {
    try {
      setSubmitting(true);
      setError(null);
      const nueva = tipo === 'empleado'
        ? await crearInvitacionEmpleado({ ...schemaEmpleado.parse(data), establecimientoId })
        : await crearInvitacionProductor({ ...data, establecimientoId });
      if (tipo === 'productor' && nueva.estado === 'USADA') {
        setSuccessMsg('El usuario ya estaba registrado y fue asociado al establecimiento. Se le envió un email de notificación.');
      } else {
        setSuccessMsg(`Invitación enviada correctamente a ${nueva.emailDestino}.`);
      }
      // Recargar la lista de invitaciones
      const invActualizadas = await getInvitacionesDe(tipo, establecimientoId);
      setInvitaciones(invActualizadas);
      handleCloseModal();
    } catch (err) {
      setError(mensajeDeError(err, 'Error al generar invitación'));
    } finally {
      setSubmitting(false);
    }
  };

  const handleEliminar = async (id: number) => {
    const confirmado = await showConfirm('¿Estás seguro de que deseas eliminar esta invitación? Esta acción no se puede deshacer.', {
      title: 'Eliminar Invitación',
      confirmText: 'Eliminar',
      danger: true,
    });
    if (!confirmado) return;
    try {
      setDeletingId(id);
      setError(null);
      await eliminarInvitacionRequest(id);
      setSuccessMsg('Invitación eliminada correctamente.');
      const invActualizadas = await getInvitacionesDe(tipo, establecimientoId);
      setInvitaciones(invActualizadas);
    } catch (err) {
      setError(mensajeDeError(err, 'Error al eliminar invitación'));
    } finally {
      setDeletingId(null);
    }
  };

  const handleCloseModal = () => {
    setShowModal(false);
    reset();
    setError(null);
  };

  return (
    <div className="vigia-page-container">
      <Container>
        <div className="vigia-page-header invitaciones-header mb-0">
          <h2 className="vigia-page-title">{textos.titulo}</h2>
          <Button
            variant="vigia"
            onClick={() => setShowModal(true)}
            disabled={!establecimiento.activo}
          >
            <i className="bi bi-person-plus-fill me-2"></i> Nuevo
          </Button>
        </div>
        <EstablecimientoPersonalNav establecimiento={establecimiento} />

        {successMsg && (
          <Alert variant="success" dismissible onClose={() => setSuccessMsg(null)}>
            {successMsg}
          </Alert>
        )}
        {error && !showModal && (
          <Alert variant="danger" dismissible onClose={() => setError(null)}>
            {error}
          </Alert>
        )}

        {/* Filtros */}
        <div className="invitaciones-filtros d-flex flex-column flex-md-row mb-4 gap-3">
          <Form.Control
            type="text"
            placeholder="Buscar por email..."
            value={emailFilter}
            onChange={(e) => setEmailFilter(e.target.value)}
            style={{ flex: 1 }}
          />
          <Form.Select 
            value={estadoFilter} 
            onChange={(e) => setEstadoFilter(e.target.value)}
            style={{ flex: 1 }}
          >
            <option value="">Todos los estados</option>
            <option value="PENDIENTE">PENDIENTE</option>
            <option value="USADA">USADA</option>
            <option value="EXPIRADA">EXPIRADA</option>
          </Form.Select>
        </div>

        {/* Tabla */}
        {loading ? (
          <PageSpinner />
        ) : (
          <div className="vigia-table-wrapper">
            <table className="vigia-table invitaciones-table">
              <thead>
                <tr>
                  <SortableTh campo="nombreCompleto" orden={orden}>Nombre Completo</SortableTh>
                  <SortableTh campo="emailDestino" orden={orden}>Email</SortableTh>
                  <SortableTh campo="estado" orden={orden}>Invitación</SortableTh>
                </tr>
              </thead>
              <tbody>
                {ordenadas.length === 0 ? (
                  <TableMessage colSpan={3}>No se encontraron invitaciones que coincidan con la búsqueda.</TableMessage>
                ) : (
                  ordenadas.map((inv, idx) => (
                    <tr key={inv.id ?? idx}>
                      <td>
                        <div className="productor-info">
                          <div className="productor-avatar">
                            {inv.nombreCompleto
                              ? inv.nombreCompleto.charAt(0).toUpperCase()
                              : inv.emailDestino.charAt(0).toUpperCase()}
                          </div>
                          <span>{inv.nombreCompleto ?? '—'}</span>
                        </div>
                      </td>
                      <td>
                        <a href={`mailto:${inv.emailDestino}`} className="email-link">
                          {inv.emailDestino}
                        </a>
                      </td>
                      <td>
                        <div className="d-flex align-items-center justify-content-between gap-2">
                          <EstadoBadge tono={TONO_ESTADO[inv.estado] ?? 'gris'} pill>{inv.estado}</EstadoBadge>
                          {inv.estado === 'PENDIENTE' && inv.id && (
                            <Button 
                              variant="outline-danger" 
                              size="sm" 
                              onClick={() => handleEliminar(inv.id as number)}
                              disabled={deletingId === inv.id}
                              title="Eliminar invitación"
                              style={{ padding: '0.2rem 0.5rem' }}
                            >
                              {deletingId === inv.id ? (
                                <Spinner animation="border" size="sm" />
                              ) : (
                                <i className="bi bi-trash"></i>
                              )}
                            </Button>
                          )}
                        </div>
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        )}
      </Container>

      {/* Modal Nueva Invitación */}
      <VigiaModal show={showModal} onHide={handleCloseModal} title={textos.modal}>
        <Form onSubmit={handleSubmit(onSubmit)}>
          <Modal.Body>
            {error && <Alert variant="danger" className="mb-3">{error}</Alert>}

            <Form.Group controlId="invitacion-email" className="mb-3">
              <Form.Label>{textos.email}</Form.Label>
              <div>
                <Form.Control
                  type="email"
                  placeholder="correo@electronico.com"
                  {...register('email')}
                  isInvalid={!!errors.email}
                />
                <Form.Control.Feedback type="invalid">
                  {errors.email?.message}
                </Form.Control.Feedback>
              </div>
            </Form.Group>

            {tipo === 'empleado' && (
              <Form.Group className="mb-4">
                <Form.Label>Rol</Form.Label>
                <Form.Select
                  {...register('rol')}
                  isInvalid={!!errors.rol}
                  defaultValue=""
                >
                  <option value="" disabled>Seleccioná el rol</option>
                  <option value="VETERINARIO">Veterinario</option>
                  <option value="CAMPERO">Campero</option>
                </Form.Select>
                <Form.Control.Feedback type="invalid">
                  {errors.rol?.message}
                </Form.Control.Feedback>
              </Form.Group>
            )}
          </Modal.Body>
          <Modal.Footer>
            <Button type="submit" variant="vigia" disabled={submitting}>
              {submitting ? <Spinner size="sm" animation="border" /> : textos.enviar}
            </Button>
          </Modal.Footer>
        </Form>
      </VigiaModal>
    </div>
  );
}
