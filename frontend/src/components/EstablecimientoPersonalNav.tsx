import { Link, NavLink } from 'react-router-dom';
import type { EstablecimientoResponse } from '../api/establecimientosApi';
import { useAuthStore } from '../store/authStore';
import '../pages/ConfiguracionEstablecimientoPage.css'; // .cfg-breadcrumb
import '../pages/AnimalDetailPage.css'; // .animal-tabs-bar

/** Breadcrumb y pestañas de Empleados e Invitaciones de un establecimiento. */
export default function EstablecimientoPersonalNav({ establecimiento }: { establecimiento: EstablecimientoResponse }) {
  const rol = useAuthStore((s) => s.rol);
  const base = `/establecimientos/${establecimiento.id}`;

  return (
    <>
      <nav className="cfg-breadcrumb" aria-label="Ubicación">
        <Link className="cfg-breadcrumb-link" to="/establecimientos">Establecimientos</Link>
        <span className="cfg-breadcrumb-sep"><i className="bi bi-chevron-right" /></span>
        <span className="cfg-breadcrumb-current cfg-breadcrumb-name" title={establecimiento.nombre}>{establecimiento.nombre}</span>
      </nav>
      {/* El administrador solo gestiona invitaciones: el listado de empleados es del productor. */}
      {rol === 'PRODUCTOR' && (
        <nav className="animal-tabs-bar" aria-label="Personal del establecimiento">
          <NavLink className={({ isActive }) => `animal-tab-btn text-decoration-none${isActive ? ' active' : ''}`} to={`${base}/empleados`}>Empleados</NavLink>
          <NavLink className={({ isActive }) => `animal-tab-btn text-decoration-none${isActive ? ' active' : ''}`} to={`${base}/invitaciones`}>Invitaciones</NavLink>
        </nav>
      )}
    </>
  );
}
