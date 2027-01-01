import { Navigate } from 'react-router-dom';
import { useAuthStore } from '../store/authStore';
import { useInactivityTimer } from '../hooks/useInactivityTimer';
import Sidebar from './Sidebar';

interface ProtectedRouteProps {
  roles?: string[];
  children: React.ReactNode;
}

export default function ProtectedRoute({ roles, children }: ProtectedRouteProps) {
  const isAuthenticated = useAuthStore((s) => s.isAuthenticated);
  const rol = useAuthStore((s) => s.rol);

  // El timer solo corre cuando el usuario está autenticado y en una ruta privada
  useInactivityTimer();

  if (!isAuthenticated) {
    return <Navigate to="/login" replace />;
  }

  if (roles && !roles.includes(rol || "")) {
    return <Navigate to="/" replace />;
  }

  return (
    <>
      <a
        href="#contenido"
        className="saltar-contenido"
        // Sin cambiar la URL: el hash se sumaría al historial de la página.
        onClick={(e) => { e.preventDefault(); document.getElementById('contenido')?.focus(); }}
      >
        Saltar al contenido
      </a>
      <div className="app-marco">
        <Sidebar />
        {/* Las páginas scrollean acá, al lado del menú, no el documento (ver .app-scroll en index.css). */}
        <main id="contenido" tabIndex={-1} className="app-scroll" style={{ flex: 1, display: 'flex', flexDirection: 'column', position: 'relative' }}>
          {children}
        </main>
      </div>
    </>
  );
}
