import { useEffect, useRef, useState } from 'react';
import Container from 'react-bootstrap/Container';
import Nav from 'react-bootstrap/Nav';
import Navbar from 'react-bootstrap/Navbar';
import Form from 'react-bootstrap/Form';
import { Link, NavLink, useNavigate } from 'react-router-dom';
import logoImg from '../assets/logo.png';
import { useAuthStore } from '../store/authStore';
import { useEstablecimientoStore } from '../store/establecimientoStore';
import 'bootstrap/dist/css/bootstrap.min.css';

function NavScroll() {
    const { rol, logout } = useAuthStore();
    const isAdmin = rol === 'ADMINISTRADOR';
    const isProductor = rol === 'PRODUCTOR';
    const isVeterinario = rol === 'VETERINARIO';
    const navigate = useNavigate();

    const [drawerOpen, setDrawerOpen] = useState(false);
    // Al abrir el menú el foco pasa adentro; al cerrarlo vuelve al botón que lo abrió.
    const abrirRef = useRef<HTMLButtonElement>(null);
    const cerrarRef = useRef<HTMLButtonElement>(null);
    useEffect(() => {
        if (!drawerOpen) return;
        const abrir = abrirRef.current;
        cerrarRef.current?.focus();
        const alPresionar = (e: KeyboardEvent) => { if (e.key === 'Escape') setDrawerOpen(false); };
        document.addEventListener('keydown', alPresionar);
        return () => {
            document.removeEventListener('keydown', alPresionar);
            abrir?.focus();
        };
    }, [drawerOpen]);

    const {
        establecimientos,
        selectedId,
        cargarEstablecimientos,
        setSelectedId,
    } = useEstablecimientoStore();

    // Load establecimientos on mount (non-admin only)
    useEffect(() => {
        if (isAdmin || !rol) return;
        cargarEstablecimientos();
    }, [isAdmin, rol, cargarEstablecimientos]);

    // NavLink marca la página actual (aria-current y .active)
    const enlaceMenu = (to: string, icono: string, texto: string) => (
        <NavLink className="mobile-drawer-link" to={to} onClick={() => setDrawerOpen(false)}>
            <i className={`bi ${icono} me-2`} aria-hidden />{texto}
        </NavLink>
    );

    const activeEstablecimientos = establecimientos.filter((e) => e.activo);

    const getDashboardRoute = () => {
        if (isAdmin) return '/establecimientos';
        return '/dashboard';
    };

    // Está dos veces en la página (barra y menú del celular): cada uno con su id.
    const establecimientoSelector = (id: string) => !isAdmin && activeEstablecimientos.length > 0 && (
        <Form.Select
            size="sm"
            value={selectedId ?? ''}
            onChange={(e) => setSelectedId(Number(e.target.value))}
            style={{
                backgroundColor: 'rgba(255,255,255,0.12)',
                color: '#fff',
                border: '1px solid rgba(255,255,255,0.25)',
                borderRadius: '8px',
                fontSize: '0.82rem',
                fontWeight: 500,
                maxWidth: '220px',
                minWidth: '140px',
                cursor: 'pointer',
                backdropFilter: 'blur(4px)',
            }}
            aria-label="Seleccionar establecimiento"
            id={id}
        >
            {activeEstablecimientos.map((e) => (
                <option key={e.id} value={e.id} style={{ color: '#1E3A5F', backgroundColor: '#fff' }}>
                    {e.nombre}
                </option>
            ))}
        </Form.Select>
    );

    return (
        <>
            {/* ── Overlay del drawer (solo mobile) ── */}
            {drawerOpen && (
                <div
                    className="d-xl-none"
                    onClick={() => setDrawerOpen(false)}
                    style={{
                        position: 'fixed',
                        inset: 0,
                        backgroundColor: 'rgba(0,0,0,0.5)',
                        zIndex: 1040,
                    }}
                />
            )}

            {/* ── Drawer lateral (solo mobile) ── */}
            <div
                className={`d-xl-none mobile-drawer${drawerOpen ? ' open' : ''}`}
                style={{
                    transform: drawerOpen ? 'translateX(0)' : 'translateX(-100%)',
                }}
            >
                {/* Header del drawer con logo */}
                <div className="mobile-drawer-header">
                    {/* Logo centrado absolutamente, no afectado por la X */}
                    <Link
                        to={getDashboardRoute()}
                        onClick={() => setDrawerOpen(false)}
                        style={{ position: 'absolute', left: '50%', transform: 'translateX(-50%)' }}
                    >
                        <img src={logoImg} alt="VigIA" style={{ maxHeight: '38px', display: 'block' }} />
                    </Link>
                    {/* Botón cerrar a la derecha */}
                    <button
                        ref={cerrarRef}
                        className="mobile-drawer-close ms-auto"
                        onClick={() => setDrawerOpen(false)}
                        aria-label="Cerrar menú"
                    >
                        <i className="bi bi-x-lg" aria-hidden />
                    </button>
                </div>

                {/* Links de navegación */}
                <nav className="mobile-drawer-nav">
                    {isAdmin ? (
                        <>
                            {enlaceMenu('/establecimientos', 'bi-building', 'Establecimientos')}
                            {enlaceMenu('/caravanas', 'bi-broadcast', 'Caravanas')}
                            {enlaceMenu('/usuarios', 'bi-people', 'Usuarios')}
                        </>
                    ) : rol === 'PENDIENTE' ? (
                        <>
                            {enlaceMenu('/invitaciones', 'bi-envelope', 'Invitaciones')}
                        </>
                    ) : (
                        <>
                            {enlaceMenu('/dashboard', 'bi-house-door', 'Inicio')}
                            {enlaceMenu('/mapa', 'bi-map', 'Mapa')}
                            {enlaceMenu('/alertas', 'bi-bell', 'Alertas')}
                            {enlaceMenu('/calendario', 'bi-calendar3', 'Calendario')}
                            {enlaceMenu('/animales', 'bi-heart-pulse', 'Animales')}
                            {enlaceMenu('/apareamientos', 'bi-diagram-3', 'Apareamientos')}
                            {isVeterinario && (
                                enlaceMenu('/diagnosticos', 'bi-clipboard2-pulse', 'Diagnósticos')
                            )}
                            {isVeterinario && selectedId && (
                                enlaceMenu(`/establecimientos/${selectedId}/configuracion`, 'bi-gear', 'Configuración')
                            )}
                            {isProductor && (
                                enlaceMenu('/establecimientos', 'bi-building', 'Establecimientos')
                            )}
                            {/* Invitaciones recibidas. Las que envía el productor están dentro de cada establecimiento. */}
                            {!isProductor && (
                                enlaceMenu('/invitaciones', 'bi-envelope', 'Invitaciones')
                            )}
                            {isProductor && selectedId && (
                                enlaceMenu(`/establecimientos/${selectedId}/configuracion`, 'bi-gear', 'Configuración')
                            )}
                        </>
                    )}
                    <a className="mobile-drawer-link text-decoration-none" href="/manual.html" target="_blank" rel="noreferrer" onClick={() => setDrawerOpen(false)}>
                        <i className="bi bi-question-circle me-2" />Ayuda
                    </a>
                </nav>

                {/* Footer del drawer: selector + logout */}
                <div className="mobile-drawer-footer">
                    <div style={{ display: 'flex', justifyContent: 'center' }}>
                        {establecimientoSelector('drawer-establecimiento-selector')}
                    </div>
                    <div className="mt-3">
                        <button
                            className="btn btn-outline-light btn-sm w-100 mb-2"
                            onClick={() => { setDrawerOpen(false); navigate('/perfil'); }}
                        >
                            Mi Perfil
                        </button>
                        <button
                            className="btn btn-outline-danger btn-sm w-100"
                            onClick={() => { setDrawerOpen(false); logout(); }}
                        >
                            Cerrar sesión
                        </button>
                    </div>
                </div>
            </div>

            {/* ── Navbar principal ── */}
            <Navbar expand="xl" style={{ backgroundColor: '#1E3A5F' }} variant="dark" className="p-0">
                <Container fluid className="px-0 px-xl-3 position-relative">

                    {/* Botón hamburguesa (mobile) — abre el drawer custom */}
                    <button
                        ref={abrirRef}
                        className="d-xl-none navbar-hamburger"
                        onClick={() => setDrawerOpen(true)}
                        aria-label="Abrir menú"
                    >
                        <span /><span /><span />
                    </button>

                    {/* Logo centrado (mobile) */}
                    <Navbar.Brand as={Link} to={getDashboardRoute()} className="d-xl-none mx-auto p-0" style={{ position: 'absolute', left: '50%', transform: 'translateX(-50%)', zIndex: 40 }}>
                        <div className="brand-trapezoid" style={{ padding: '10px 28px' }}>
                            <img src={logoImg} alt="VigIA" className="navbar-logo" style={{ maxHeight: '44px' }} />
                        </div>
                    </Navbar.Brand>

                    {/* Selector (Desktop) posicionado absoluto a la izquierda */}
                    <div className="d-none d-xl-flex align-items-center gap-2 position-absolute start-0 ps-4" style={{ top: '50%', transform: 'translateY(-50%)', zIndex: 20 }}>
                        {establecimientoSelector('navbar-establecimiento-selector')}
                        {/* El veterinario no ve /establecimientos: configura el establecimiento activo desde acá */}
                        {(isVeterinario || isProductor) && selectedId && (
                            <Link
                                to={`/establecimientos/${selectedId}/configuracion`}
                                className="btn btn-sm d-flex align-items-center"
                                title="Configuración del establecimiento"
                                aria-label="Configuración del establecimiento"
                                style={{
                                    backgroundColor: 'rgba(255,255,255,0.12)',
                                    color: '#fff',
                                    border: '1px solid rgba(255,255,255,0.25)',
                                    borderRadius: '8px',
                                }}
                            >
                                <i className="bi bi-gear" />
                            </Link>
                        )}
                    </div>

                    {/* Collapse solo para Desktop */}
                    <Navbar.Collapse id="navbarScroll" className="text-center">
                        <Nav className="me-auto align-items-center flex-grow-1 justify-content-xl-end pe-xl-4 mb-2 mb-xl-0 mt-3 mt-xl-0" style={{ flexBasis: 0 }}>
                            {isAdmin ? (
                                <>
                                    <Nav.Link as={NavLink} to="/establecimientos" className="mx-2 fw-semibold">Establecimientos</Nav.Link>
                                    <Nav.Link as={NavLink} to="/caravanas" className="mx-2 fw-semibold">Caravanas</Nav.Link>
                                </>
                            ) : rol === 'PENDIENTE' ? (
                                <>
                                </>
                            ) : (
                                <>
                                    <Nav.Link as={NavLink} to="/dashboard" className="mx-2 fw-semibold">Inicio</Nav.Link>
                                    {isProductor && (
                                        <Nav.Link as={NavLink} to="/establecimientos" className="mx-2 fw-semibold">Establecimientos</Nav.Link>
                                    )}
                                    <Nav.Link as={NavLink} to="/animales" className="mx-2 fw-semibold">Animales</Nav.Link>
                                    <Nav.Link as={NavLink} to="/apareamientos" className="mx-2 fw-semibold">Apareamientos</Nav.Link>
                                    {isVeterinario && (
                                        <Nav.Link as={NavLink} to="/diagnosticos" className="mx-2 fw-semibold">Diagnósticos</Nav.Link>
                                    )}
                                </>
                            )}
                        </Nav>

                        <Navbar.Brand as={Link} to={rol === 'PENDIENTE' ? '/invitaciones' : getDashboardRoute()} className="mx-0 d-none d-xl-block p-0 align-self-start" style={{ zIndex: 10 }}>
                            <div className="brand-trapezoid">
                                <img src={logoImg} alt="VigIA" className="navbar-logo" />
                            </div>
                        </Navbar.Brand>

                        <Nav className="ms-auto align-items-center flex-grow-1 justify-content-xl-start ps-xl-4 mb-3 mb-xl-0" style={{ flexBasis: 0 }}>
                            {isAdmin ? (
                                <Nav.Link as={NavLink} to="/usuarios" className="mx-2 fw-semibold">Usuarios</Nav.Link>
                            ) : rol === 'PENDIENTE' ? (
                                <>
                                    <Nav.Link as={NavLink} to="/invitaciones" className="mx-2 fw-semibold">Invitaciones</Nav.Link>
                                </>
                            ) : (
                                <>
                                    <Nav.Link as={NavLink} to="/mapa" className="mx-2 fw-semibold">Mapa</Nav.Link>
                                    <Nav.Link as={NavLink} to="/alertas" className="mx-2 fw-semibold">Alertas</Nav.Link>
                                    <Nav.Link as={NavLink} to="/calendario" className="mx-2 fw-semibold">Calendario</Nav.Link>
                                    {!isProductor && (
                                        <Nav.Link as={NavLink} to="/invitaciones" className="mx-2 fw-semibold">Invitaciones</Nav.Link>
                                    )}
                                </>
                            )}
                        </Nav>
                    </Navbar.Collapse>

                    {/* Opciones de usuario (Desktop) posicionadas absoluto a la derecha */}
                    <div className="d-none d-xl-flex align-items-center gap-3 position-absolute end-0 pe-4" style={{ top: '50%', transform: 'translateY(-50%)', zIndex: 20 }}>
                        <Nav className="gap-3">
                            <Nav.Link href="/manual.html" target="_blank" rel="noreferrer" className="fw-semibold px-0" title="Ayuda: manual de usuario">
                                <i className="bi bi-question-circle me-1" /> <span className="navbar-texto">Ayuda</span>
                            </Nav.Link>
                            <Nav.Link as={NavLink} to="/perfil" className="fw-semibold px-0" title="Mi Perfil">
                                <i className="bi bi-person-circle me-1" /> <span className="navbar-texto">Mi Perfil</span>
                            </Nav.Link>
                        </Nav>
                        <button
                            className="btn btn-sm d-flex align-items-center gap-1 btn-salir-navbar"
                            onClick={logout} title="Salir"
                            style={{
                                backgroundColor: 'rgba(255,255,255,0.12)',
                                color: '#fff',
                                border: '1px solid rgba(255,255,255,0.25)',
                                borderRadius: '8px',
                                fontSize: '0.82rem',
                                fontWeight: 500,
                                backdropFilter: 'blur(4px)',
                            }}
                        >
                            <i className="bi bi-box-arrow-right" /> <span className="navbar-texto">Salir</span>
                        </button>
                    </div>
                </Container>
            </Navbar>
        </>
    );
}

export default NavScroll;