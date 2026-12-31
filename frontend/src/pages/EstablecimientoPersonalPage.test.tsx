import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import EstablecimientoPersonalPage from './EstablecimientoPersonalPage';
import { getEstablecimientos, type EstablecimientoResponse } from '../api/establecimientosApi';
import { crearInvitacionEmpleado, crearInvitacionProductor, getInvitacionesEmpleado, getInvitacionesProductor } from '../api/invitacionesApi';
import { getEmpleados } from '../api/usuariosApi';
import { useAuthStore } from '../store/authStore';
import { useEstablecimientoStore } from '../store/establecimientoStore';

vi.mock('../api/establecimientosApi');
vi.mock('../api/invitacionesApi');
vi.mock('../api/usuariosApi');

const est = (id: number, activo = true) =>
  ({ id, nombre: 'La Unión', activo, latitud: -34, longitud: -58 }) as EstablecimientoResponse;

const renderEn = (url: string) => render(
  <MemoryRouter initialEntries={[url]}>
    <Routes>
      <Route path="/establecimientos/:id/empleados" element={<EstablecimientoPersonalPage seccion="empleados" />} />
      <Route path="/establecimientos/:id/invitaciones" element={<EstablecimientoPersonalPage seccion="invitaciones" />} />
    </Routes>
  </MemoryRouter>);

describe('EstablecimientoPersonalPage', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(getEstablecimientos).mockResolvedValue([est(1), est(2), est(3, false)]);
    vi.mocked(getEmpleados).mockResolvedValue([]);
    vi.mocked(getInvitacionesProductor).mockResolvedValue([
      { id: 10, emailDestino: 'uno@test.com', rol: 'PRODUCTOR', estado: 'PENDIENTE', establecimiento: 'La Unión', establecimientoId: 1 },
      { id: 20, emailDestino: 'dos@test.com', rol: 'PRODUCTOR', estado: 'PENDIENTE', establecimiento: 'La Unión', establecimientoId: 2 },
    ]);
  });

  it('productor: carga los empleados del establecimiento de la URL, no del elegido en la navbar', async () => {
    useAuthStore.setState({ rol: 'PRODUCTOR' });
    useEstablecimientoStore.setState({ selectedId: 1 });
    renderEn('/establecimientos/2/empleados');

    expect(await screen.findByRole('link', { name: 'Empleados' })).toHaveAttribute('aria-current', 'page');
    expect(screen.getByRole('link', { name: 'Invitaciones' })).toHaveAttribute('href', '/establecimientos/2/invitaciones');
    expect(getEmpleados).toHaveBeenCalledWith(2);
  });

  it('administrador: ve e invita solo en ese establecimiento, aunque otro tenga el mismo nombre', async () => {
    useAuthStore.setState({ rol: 'ADMINISTRADOR' });
    vi.mocked(crearInvitacionProductor).mockResolvedValue({ emailDestino: 'x@test.com', rol: 'PRODUCTOR', estado: 'PENDIENTE' });
    renderEn('/establecimientos/2/invitaciones');

    expect(await screen.findByText('dos@test.com')).toBeInTheDocument();
    expect(screen.queryByText('uno@test.com')).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /Nuevo/ }));
    fireEvent.change(screen.getByLabelText('Email del Productor'), { target: { value: 'x@test.com' } });
    fireEvent.click(screen.getByRole('button', { name: 'Invitar' }));
    await waitFor(() => expect(crearInvitacionProductor).toHaveBeenCalledWith({ email: 'x@test.com', establecimientoId: 2 }));
  });

  it('productor: invita empleados con rol obligatorio', async () => {
    useAuthStore.setState({ rol: 'PRODUCTOR' });
    vi.mocked(getInvitacionesEmpleado).mockResolvedValue([]);
    vi.mocked(crearInvitacionEmpleado).mockResolvedValue({ emailDestino: 'x@test.com', rol: 'CAMPERO', estado: 'PENDIENTE' });
    renderEn('/establecimientos/2/invitaciones');

    expect(await screen.findByText('Personal Invitado')).toBeInTheDocument();
    expect(getInvitacionesEmpleado).toHaveBeenCalledWith(2);
    fireEvent.click(await screen.findByRole('button', { name: /Nuevo/ }));
    fireEvent.change(screen.getByPlaceholderText('correo@electronico.com'), { target: { value: 'x@test.com' } });
    fireEvent.click(screen.getByRole('button', { name: 'Generar Invitación' }));
    expect(await screen.findByText('Debe ser un rol válido')).toBeInTheDocument();
    expect(crearInvitacionEmpleado).not.toHaveBeenCalled();

    fireEvent.change(screen.getByDisplayValue('Seleccioná el rol'), { target: { value: 'CAMPERO' } });
    fireEvent.click(screen.getByRole('button', { name: 'Generar Invitación' }));
    await waitFor(() => expect(crearInvitacionEmpleado)
      .toHaveBeenCalledWith({ email: 'x@test.com', rol: 'CAMPERO', establecimientoId: 2 }));
    expect(crearInvitacionProductor).not.toHaveBeenCalled();
  });

  it('no deja invitar en un establecimiento inactivo', async () => {
    useAuthStore.setState({ rol: 'ADMINISTRADOR' });
    renderEn('/establecimientos/3/invitaciones');
    expect(await screen.findByRole('button', { name: /Nuevo/ })).toBeDisabled();
  });

  it('avisa si el establecimiento no existe o es ajeno', async () => {
    useAuthStore.setState({ rol: 'PRODUCTOR' });
    renderEn('/establecimientos/99/empleados');
    expect(await screen.findByRole('alert')).toHaveTextContent('no tenés acceso');
    expect(getEmpleados).not.toHaveBeenCalled();
  });
});
