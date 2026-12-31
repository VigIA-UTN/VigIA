import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { Alert, Container } from 'react-bootstrap';
import { getEstablecimientos } from '../api/establecimientosApi';
import type { EstablecimientoResponse } from '../api/establecimientosApi';
import PageSpinner from '../components/ui/PageSpinner';
import { useAuthStore } from '../store/authStore';
import EmpleadosPage from './EmpleadosPage';
import InvitacionesPage from './InvitacionesPage';

/** Empleados e invitaciones del establecimiento de la URL (no del elegido en la navbar). */
export default function EstablecimientoPersonalPage({ seccion }: { seccion: 'empleados' | 'invitaciones' }) {
  const { id } = useParams<{ id: string }>();
  const rol = useAuthStore((s) => s.rol);
  const [establecimientos, setEstablecimientos] = useState<EstablecimientoResponse[] | null>(null);
  const [error, setError] = useState(false);

  useEffect(() => {
    // Devuelve todos al administrador y solo los propios al productor.
    getEstablecimientos().then(setEstablecimientos).catch(() => setError(true));
  }, []);

  const establecimiento = establecimientos?.find((e) => e.id === Number(id));

  if (!establecimiento) {
    return (
      <div className="vigia-page-container">
        <Container>
          {!establecimientos && !error ? (
            <PageSpinner />
          ) : (
            <Alert variant="danger">
              {error ? 'Error al cargar el establecimiento.' : 'No se encontró el establecimiento o no tenés acceso.'}{' '}
              <Link to="/establecimientos">Volver a Establecimientos</Link>
            </Alert>
          )}
        </Container>
      </div>
    );
  }

  if (seccion === 'empleados') return <EmpleadosPage key={establecimiento.id} establecimiento={establecimiento} />;
  return (
    <InvitacionesPage
      key={establecimiento.id}
      establecimiento={establecimiento}
      tipo={rol === 'ADMINISTRADOR' ? 'productor' : 'empleado'}
    />
  );
}
