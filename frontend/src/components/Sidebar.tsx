import { startTransition, useEffect, useOptimistic, useRef, useState, useSyncExternalStore, type FocusEvent, type ReactElement } from 'react';
import { Dropdown, Offcanvas, OverlayTrigger, Tooltip } from 'react-bootstrap';
import { useQuery } from '@tanstack/react-query';
import { Link, NavLink, useLocation } from 'react-router-dom';
import logoImg from '../assets/logo.png';
import { getResumenAlertas } from '../api/alertaApi';
import { useAlertasStream } from '../hooks/useAlertasStream';
import { useAuthStore } from '../store/authStore';
import { useEstablecimientoStore } from '../store/establecimientoStore';
import 'bootstrap/dist/css/bootstrap.min.css';
import './Sidebar.css';

interface Enlace { to: string; icono: string; texto: string }
interface Grupo { titulo?: string; enlaces: Enlace[] }

const CLAVE_ABIERTA = 'vigia-sidebar-abierta';

function useMedia(consulta: string) {
  return useSyncExternalStore(
    (avisar) => {
      const media = window.matchMedia(consulta);
      media.addEventListener('change', avisar);
      return () => media.removeEventListener('change', avisar);
    },
    () => window.matchMedia(consulta).matches,
  );
}

/** Secciones de cada rol, en el mismo orden en todas las pantallas. */
function gruposDe(rol: string | null, selectedId: number | null): Grupo[] {
  if (rol === 'ADMINISTRADOR') {
    return [{
      enlaces: [
        { to: '/establecimientos', icono: 'bi-building', texto: 'Establecimientos' },
        { to: '/caravanas', icono: 'bi-broadcast', texto: 'Caravanas' },
        { to: '/usuarios', icono: 'bi-people', texto: 'Usuarios' },
      ],
    }];
  }
  const invitaciones = { to: '/invitaciones', icono: 'bi-envelope', texto: 'Invitaciones' };
  if (rol === 'PENDIENTE') return [{ enlaces: [invitaciones] }];

  const esProductor = rol === 'PRODUCTOR';
  const esVeterinario = rol === 'VETERINARIO';
  return [
    {
      enlaces: [
        { to: '/dashboard', icono: 'bi-house-door', texto: 'Inicio' },
        { to: '/mapa', icono: 'bi-map', texto: 'Mapa' },
        { to: '/alertas', icono: 'bi-bell', texto: 'Alertas' },
        { to: '/calendario', icono: 'bi-calendar3', texto: 'Calendario' },
      ],
    },
    {
      titulo: 'Rodeo',
      enlaces: [
        { to: '/animales', icono: 'bi-heart-pulse', texto: 'Animales' },
        { to: '/apareamientos', icono: 'bi-diagram-3', texto: 'Apareamientos' },
        ...(esVeterinario ? [{ to: '/diagnosticos', icono: 'bi-clipboard2-pulse', texto: 'Diagnósticos' }] : []),
      ],
    },
    {
      titulo: 'Gestión',
      enlaces: [
        ...(esProductor ? [{ to: '/establecimientos', icono: 'bi-building', texto: 'Establecimientos' }] : []),
        ...((esProductor || esVeterinario) && selectedId
          ? [{ to: `/establecimientos/${selectedId}/configuracion`, icono: 'bi-gear', texto: 'Configuración' }] : []),
        // Invitaciones recibidas. Las que envía el productor están dentro de cada establecimiento.
        ...(esProductor ? [] : [invitaciones]),
      ],
    },
  ];
}

/** Alertas pendientes del establecimiento elegido, al día con la conexión en vivo que comparten las páginas. */
function useAlertasPendientes(establecimientoId: number | null) {
  const { data, refetch } = useQuery({
    queryKey: ['alertas-resumen', establecimientoId],
    queryFn: () => getResumenAlertas(establecimientoId!),
    enabled: !!establecimientoId,
  });
  // Un modelo puede generar muchas alertas juntas: se pide el total una sola vez, cuando terminan de llegar.
  const espera = useRef<ReturnType<typeof setTimeout>>(undefined);
  const actualizar = () => {
    clearTimeout(espera.current);
    espera.current = setTimeout(() => void refetch(), 500);
  };
  useEffect(() => () => clearTimeout(espera.current), []);
  useAlertasStream(establecimientoId, actualizar, actualizar);
  return data;
}

/** En la tira los textos no se ven: el nombre aparece al lado del ícono, con el mouse o con el teclado. */
function ConNombre({ texto, activo, children }: { texto: string; activo: boolean; children: ReactElement }) {
  return (
    // show={false} y no sacarle el trigger: si el menú se abre con el nombre a la vista, también lo cierra
    <OverlayTrigger placement="right" trigger={['hover', 'focus']} show={activo ? undefined : false} overlay={<Tooltip className="sidebar-nombre">{texto}</Tooltip>}>
      {children}
    </OverlayTrigger>
  );
}

/**
 * Navegación de las páginas privadas.
 * - Celular: barra superior y cajón.
 * - Mapa y pantallas de menos de 1200 px: tira de íconos que al abrirse flota sobre la página, sin cambiarle el ancho.
 * - Resto: abierta empuja el contenido, y se recuerda si quedó abierta o cerrada.
 */
export default function Sidebar() {
  const { rol, email, logout } = useAuthStore();
  const { establecimientos, selectedId, carga, cargarEstablecimientos, setSelectedId } = useEstablecimientoStore();
  const { pathname } = useLocation();
  // La ruta cambia recién cuando la página nueva terminó de armarse: el enlace tocado se marca antes, en el momento.
  const [marcada, marcar] = useOptimistic(pathname);

  const esCelular = !useMedia('(min-width: 768px)');
  const esAncha = useMedia('(min-width: 1200px)');
  const flota = pathname === '/mapa' || !esAncha;

  const [fijada, setFijada] = useState(() => localStorage.getItem(CLAVE_ABIERTA) !== 'no');
  // Abierta encima de la página (flotando o cajón). Guarda en cuál: al navegar queda cerrada sola.
  const [encimaDe, setEncimaDe] = useState<string | null>(null);
  const encima = encimaDe === pathname;
  const abierta = esCelular || (flota ? encima : fijada);
  const cerrarEncima = () => setEncimaDe(null);

  const alternarRef = useRef<HTMLButtonElement>(null);

  const alternar = () => {
    if (flota) {
      setEncimaDe(encima ? null : pathname);
      return;
    }
    localStorage.setItem(CLAVE_ABIERTA, fijada ? 'no' : 'si');
    setFijada(!fijada);
  };

  useEffect(() => {
    if (rol && rol !== 'ADMINISTRADOR') void cargarEstablecimientos();
  }, [rol, cargarEstablecimientos]);

  // El cajón del celular ya trae su Escape (Offcanvas)
  const flotando = !esCelular && flota && encima;
  useEffect(() => {
    if (!flotando) return;
    const alPresionar = (e: KeyboardEvent) => {
      // Con el menú de la cuenta abierto, Escape cierra solo ese menú
      if (e.key !== 'Escape' || document.querySelector('.sidebar .dropdown-menu.show')) return;
      setEncimaDe(null);
      alternarRef.current?.focus();
    };
    document.addEventListener('keydown', alPresionar, true);
    return () => document.removeEventListener('keydown', alPresionar, true);
  }, [flotando]);

  const conEstablecimiento = rol !== 'ADMINISTRADOR' && rol !== 'PENDIENTE';
  const resumen = useAlertasPendientes(conEstablecimiento ? selectedId : null);
  const pendientes = resumen ? resumen.reproductivo + resumen.sanitario + resumen.geoespacial : 0;
  const activos = establecimientos.filter((e) => e.activo);
  const elegido = activos.find((e) => e.id === selectedId);
  const grupos = gruposDe(rol, selectedId);
  const inicio = grupos[0].enlaces[0].to;
  const nombrar = !abierta;

  const avisoPendientes = pendientes > 0 && (
    <span id="sidebar-pendientes" hidden>{pendientes === 1 ? '1 alerta pendiente' : `${pendientes} alertas pendientes`}</span>
  );

  const enlace = ({ to, icono, texto }: Enlace) => {
    const conContador = to === '/alertas' && pendientes > 0;
    // La configuración del establecimiento elegido tiene su propio enlace: no se marcan los dos
    const exacto = to === '/establecimientos' && grupos.some((g) => g.enlaces.some((e) => e.to !== to && e.to === pathname));
    return (
      <li key={to}>
        <ConNombre texto={conContador ? `${texto} (${pendientes})` : texto} activo={nombrar}>
          <NavLink className={({ isActive }) => `sidebar-item${(marcada === pathname ? isActive : to === marcada) ? ' active' : ''}`}
            to={to} end={exacto} onClick={(e) => { cerrarEncima(); if (!e.ctrlKey && !e.metaKey && !e.shiftKey) startTransition(() => marcar(to)); }}
            aria-describedby={conContador ? 'sidebar-pendientes' : undefined}>
            <i className={`bi ${icono}`} aria-hidden />
            <span className="sidebar-texto">{texto}</span>
            {conContador && <span className="sidebar-contador" aria-hidden>{pendientes > 99 ? '99+' : pendientes}</span>}
          </NavLink>
        </ConNombre>
      </li>
    );
  };

  const selector = () => {
    if (!conEstablecimiento) return null;
    if (!activos.length) {
      if (carga !== 'error') return null;
      return (
        <ConNombre texto="No se cargaron los establecimientos. Reintentar" activo={nombrar}>
          <button type="button" className="sidebar-item" onClick={() => void cargarEstablecimientos()}>
            <i className="bi bi-arrow-clockwise" aria-hidden />
            <span className="sidebar-texto sidebar-texto-largo">No se cargaron los establecimientos. Reintentar</span>
          </button>
        </ConNombre>
      );
    }
    // Con uno solo no hay nada que elegir: queda el nombre
    if (activos.length === 1 && elegido) {
      return (
        <ConNombre texto={elegido.nombre} activo={nombrar}>
          <div className="sidebar-item sidebar-unico" title={abierta ? elegido.nombre : undefined}>
            <i className="bi bi-geo-alt" aria-hidden />
            <span className="sidebar-texto sidebar-selector-nombre">{elegido.nombre}</span>
          </div>
        </ConNombre>
      );
    }
    return (
      <Dropdown drop={abierta ? 'down' : 'end'}>
        <Dropdown.Toggle as="button" type="button" bsPrefix="sidebar-item" id="establecimiento-selector"
          aria-label={`Establecimiento: ${elegido?.nombre ?? 'sin elegir'}. Cambiar`} title={elegido?.nombre ?? 'Elegir establecimiento'}>
          <i className="bi bi-geo-alt" aria-hidden />
          <span className="sidebar-texto sidebar-selector-nombre">{elegido?.nombre ?? 'Elegir establecimiento'}</span>
          <i className="bi bi-chevron-expand sidebar-flecha" aria-hidden />
        </Dropdown.Toggle>
        <Dropdown.Menu className="sidebar-lista">
          {activos.map(({ id, nombre }) => (
            <Dropdown.Item key={id} as="button" type="button" aria-current={id === selectedId || undefined}
              onClick={() => { setSelectedId(id); cerrarEncima(); }}>
              <span>{nombre}</span>
              {id === selectedId && <i className="bi bi-check-lg" aria-hidden />}
            </Dropdown.Item>
          ))}
        </Dropdown.Menu>
      </Dropdown>
    );
  };

  const pie = (
    <div className="sidebar-pie">
      <ConNombre texto="Ayuda" activo={nombrar}>
        <a className="sidebar-item" href="/manual.html" target="_blank" rel="noopener" onClick={cerrarEncima}>
          <i className="bi bi-question-circle" aria-hidden />
          <span className="sidebar-texto">Ayuda</span>
        </a>
      </ConNombre>
      <Dropdown drop={abierta ? 'up' : 'end'}>
        <Dropdown.Toggle as="button" type="button" bsPrefix="sidebar-item" aria-label="Mi cuenta" title={nombrar ? 'Mi cuenta' : undefined}>
          <i className="bi bi-person-circle" aria-hidden />
          <span className="sidebar-texto">{email ?? 'Mi cuenta'}</span>
          <i className="bi bi-chevron-expand sidebar-flecha" aria-hidden />
        </Dropdown.Toggle>
        <Dropdown.Menu className="sidebar-cuenta">
          {/* Con la invitación sin aceptar todavía no hay perfil */}
          {rol !== 'PENDIENTE' && (
            <Dropdown.Item as={NavLink} to="/perfil" onClick={cerrarEncima}><i className="bi bi-person me-2" aria-hidden />Mi Perfil</Dropdown.Item>
          )}
          <Dropdown.Item as="button" type="button" onClick={logout}>
            <i className="bi bi-box-arrow-right me-2" aria-hidden />Cerrar sesión
          </Dropdown.Item>
        </Dropdown.Menu>
      </Dropdown>
    </div>
  );

  const contenido = (
    <>
      <div className="sidebar-establecimiento">{selector()}</div>
      <div className="sidebar-secciones">
        {grupos.map(({ titulo, enlaces }, i) => enlaces.length > 0 && (
          <div className="sidebar-grupo" key={titulo ?? i}>
            {titulo && <div className="sidebar-titulo" id={`sidebar-grupo-${i}`}><span>{titulo}</span></div>}
            <ul aria-labelledby={titulo && `sidebar-grupo-${i}`}>{enlaces.map(enlace)}</ul>
          </div>
        ))}
      </div>
      {pie}
    </>
  );

  const logo = (
    <Link className="sidebar-logo" to={inicio} onClick={cerrarEncima}><img src={logoImg} alt="VigIA" /></Link>
  );

  if (esCelular) {
    return (
      <header className="sidebar-barra">
        {avisoPendientes}
        <button type="button" className="sidebar-alternar" aria-label="Abrir menú" onClick={() => setEncimaDe(pathname)}
          aria-describedby={pendientes > 0 ? 'sidebar-pendientes' : undefined}>
          <i className="bi bi-list" aria-hidden />
          {pendientes > 0 && <span className="sidebar-punto" />}
        </button>
        <span className="sidebar-barra-nombre">{elegido?.nombre}</span>
        {logo}
        <Offcanvas show={encima} onHide={cerrarEncima} className="sidebar-cajon" aria-label="Menú">
          <nav className="sidebar abierta" aria-label="Menú principal">
            <div className="sidebar-cabecera">
              <button type="button" className="sidebar-alternar" aria-label="Cerrar menú" onClick={cerrarEncima}>
                <i className="bi bi-x-lg" aria-hidden />
              </button>
              {logo}
            </div>
            {contenido}
          </nav>
        </Offcanvas>
      </header>
    );
  }

  const alSalirElFoco = (e: FocusEvent) => {
    if (flotando && e.relatedTarget && !e.currentTarget.contains(e.relatedTarget)) cerrarEncima();
  };

  return (
    <div className={`sidebar-hueco${flota ? ' flota' : ''}${abierta ? ' abierta' : ''}`}>
      {avisoPendientes}
      {flotando && <div className="sidebar-fondo" onClick={cerrarEncima} />}
      <nav className={`sidebar${abierta ? ' abierta' : ''}`} aria-label="Menú principal" onBlur={alSalirElFoco}>
        <div className="sidebar-cabecera">
          <button ref={alternarRef} type="button" className="sidebar-alternar" onClick={alternar}
            aria-label={abierta ? 'Contraer menú' : 'Expandir menú'} title={abierta ? 'Contraer menú' : 'Expandir menú'}>
            <i className="bi bi-list" aria-hidden />
          </button>
          {abierta && logo}
        </div>
        {contenido}
      </nav>
    </div>
  );
}
