import { BrowserRouter, Routes, Route, Navigate } from 'react-router-dom';
import LoginPage from './pages/LoginPage';
import MapPage from './pages/MapPage';
import ProtectedRoute from './components/ProtectedRoute';
import EstablecimientosPage from './pages/EstablecimientosPage';
import InvitacionesPendientesPage from './pages/InvitacionesPendientesPage';
import AcceptInvitationPage from './pages/AcceptInvitationPage';
import OAuth2CallbackPage from './pages/OAuth2CallbackPage';
import UsuariosAdminPage from './pages/UsuariosAdminPage';
import CaravanasPage from './pages/CaravanasPage';
import { useAuthStore } from './store/authStore';
import EstablecimientoPersonalPage from './pages/EstablecimientoPersonalPage';
import AnimalesPage from './pages/AnimalesPage';
import AnimalDetailPage from './pages/AnimalDetailPage';
import ApareamientosPage from './pages/ApareamientosPage';
import DiagnosticosPage from './pages/DiagnosticosPage';
import AlertasPage from './pages/AlertasPage';
import CalendarioPage from './pages/CalendarioPage';
import GoogleCalendarCallbackPage from './pages/GoogleCalendarCallbackPage';
import DashboardPage from './pages/DashboardPage';
import PerfilPage from './pages/PerfilPage';
import ConfiguracionEstablecimientoPage from './pages/ConfiguracionEstablecimientoPage';
import LandingPage from './pages/LandingPage';
import DialogHost from './components/DialogHost';

function InvitacionesRouter() {
  const rol = useAuthStore(state => state.rol);
  // Las invitaciones que envían están dentro de cada establecimiento.
  if (rol === 'ADMINISTRADOR' || rol === 'PRODUCTOR') return <Navigate to="/establecimientos" replace />;
  if (rol === 'VETERINARIO' || rol === 'CAMPERO' || rol === 'PENDIENTE') return <InvitacionesPendientesPage />;
  return <Navigate to="/" replace />;
}

function RootRouter() {
  const rol = useAuthStore(state => state.rol);
  if (rol === 'ADMINISTRADOR') return <Navigate to="/establecimientos" replace />;
  if (rol === 'PENDIENTE') return <Navigate to="/invitaciones" replace />;
  if (!rol) return <LandingPage />;
  return <Navigate to="/dashboard" replace />;
}

function PublicOnlyRoute({ children }: { children: React.ReactNode }) {
  const isAuthenticated = useAuthStore(state => state.isAuthenticated);
  if (isAuthenticated) return <Navigate to="/" replace />;
  return <>{children}</>;
}

function App() {
  return (
    <BrowserRouter>
      <Routes>
        <Route path="/login" element={<PublicOnlyRoute><LoginPage /></PublicOnlyRoute>} />
        <Route path="/aceptar-invitacion" element={<AcceptInvitationPage />} />
        <Route path="/oauth2/callback" element={<OAuth2CallbackPage />} />
        <Route
          path="/mapa"
          element={
            <ProtectedRoute>
              <MapPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/dashboard"
          element={
            <ProtectedRoute roles={['PRODUCTOR', 'VETERINARIO', 'CAMPERO']}>
              <DashboardPage />
            </ProtectedRoute>
          }
        />
        <Route path="/" element={<RootRouter />} />
        <Route path="/landing" element={<LandingPage />} />
        <Route
          path="/establecimientos"
          element={
            <ProtectedRoute roles={['ADMINISTRADOR', 'PRODUCTOR']}>
              <EstablecimientosPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/invitaciones"
          element={
            <ProtectedRoute roles={['ADMINISTRADOR', 'PRODUCTOR', 'VETERINARIO', 'CAMPERO', 'PENDIENTE']}>
              <InvitacionesRouter />
            </ProtectedRoute>
          }
        />
        <Route
          path="/usuarios"
          element={
            <ProtectedRoute roles={['ADMINISTRADOR']}>
              <UsuariosAdminPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/caravanas"
          element={
            <ProtectedRoute roles={['ADMINISTRADOR']}>
              <CaravanasPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/establecimientos/:id/empleados"
          element={
            <ProtectedRoute roles={['PRODUCTOR']}>
              <EstablecimientoPersonalPage seccion="empleados" />
            </ProtectedRoute>
          }
        />
        <Route
          path="/establecimientos/:id/invitaciones"
          element={
            <ProtectedRoute roles={['ADMINISTRADOR', 'PRODUCTOR']}>
              <EstablecimientoPersonalPage seccion="invitaciones" />
            </ProtectedRoute>
          }
        />
        <Route
          path="/animales"
          element={
            <ProtectedRoute roles={['PRODUCTOR', 'VETERINARIO', 'CAMPERO']}>
              <AnimalesPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/animales/:id"
          element={
            <ProtectedRoute roles={['PRODUCTOR', 'VETERINARIO', 'CAMPERO']}>
              <AnimalDetailPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/apareamientos"
          element={
            <ProtectedRoute roles={['PRODUCTOR', 'VETERINARIO', 'CAMPERO']}>
              <ApareamientosPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/diagnosticos"
          element={
            <ProtectedRoute roles={['VETERINARIO']}>
              <DiagnosticosPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/alertas"
          element={
            <ProtectedRoute roles={['PRODUCTOR', 'VETERINARIO', 'CAMPERO']}>
              <AlertasPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/calendario"
          element={
            <ProtectedRoute roles={['PRODUCTOR', 'VETERINARIO', 'CAMPERO']}>
              <CalendarioPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/calendario/google"
          element={
            <ProtectedRoute roles={['PRODUCTOR', 'VETERINARIO', 'CAMPERO']}>
              <GoogleCalendarCallbackPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/perfil"
          element={
            <ProtectedRoute roles={['ADMINISTRADOR', 'PRODUCTOR', 'VETERINARIO', 'CAMPERO']}>
              <PerfilPage />
            </ProtectedRoute>
          }
        />
        <Route
          path="/establecimientos/:id/configuracion"
          element={
            <ProtectedRoute roles={['ADMINISTRADOR', 'PRODUCTOR', 'VETERINARIO']}>
              <ConfiguracionEstablecimientoPage />
            </ProtectedRoute>
          }
        />
        {/* Cualquier ruta no encontrada redirige al root */}
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
      <DialogHost />
    </BrowserRouter>
  );
}

export default App;
