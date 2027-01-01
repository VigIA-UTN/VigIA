import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router-dom';
import Sidebar from './Sidebar';
import { getResumenAlertas } from '../api/alertaApi';
import { getEstablecimientos } from '../api/establecimientosApi';
import { useAuthStore } from '../store/authStore';
import { useEstablecimientoStore } from '../store/establecimientoStore';

vi.mock('../api/alertaApi', () => ({ getResumenAlertas: vi.fn() }));
vi.mock('../api/establecimientosApi', () => ({ getEstablecimientos: vi.fn() }));
vi.mock('../hooks/useAlertasStream', () => ({ useAlertasStream: () => false }));

const ESTABLECIMIENTOS = [{ id: 7, nombre: 'La Esperanza', activo: true }, { id: 8, nombre: 'El Ombú', activo: true }];

function montar({ rol = 'PRODUCTOR', ruta = '/animales', ancho = 1366 } = {}) {
  vi.stubGlobal('matchMedia', (consulta: string) => ({
    matches: ancho >= Number(/min-width: (\d+)px/.exec(consulta)?.[1] ?? Infinity),
    addEventListener: () => {}, removeEventListener: () => {}, addListener: () => {}, removeListener: () => {},
  }));
  useAuthStore.setState({ rol, email: 'ana@campo.com', token: 't', isAuthenticated: true });
  return render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <MemoryRouter initialEntries={[ruta]}><Sidebar /></MemoryRouter>
    </QueryClientProvider>,
  );
}
const menu = () => screen.getByRole('navigation', { name: 'Menú principal' });
const abierta = () => menu().classList.contains('abierta');
const enlaces = () => within(menu()).getAllByRole('link').map((a) => a.textContent).filter(Boolean);

describe('Sidebar', () => {
  beforeEach(() => {
    localStorage.clear();
    vi.mocked(getResumenAlertas).mockResolvedValue({ reproductivo: 4, sanitario: 7, geoespacial: 2 });
    vi.mocked(getEstablecimientos).mockResolvedValue(ESTABLECIMIENTOS as never);
    useEstablecimientoStore.setState({ establecimientos: ESTABLECIMIENTOS, selectedId: 7, carga: 'lista' });
  });
  afterEach(() => vi.unstubAllGlobals());

  it.each([
    ['PRODUCTOR', ['Inicio', 'Mapa', 'Alertas', 'Calendario', 'Animales', 'Apareamientos', 'Establecimientos', 'Configuración', 'Ayuda']],
    ['VETERINARIO', ['Inicio', 'Mapa', 'Alertas', 'Calendario', 'Animales', 'Apareamientos', 'Diagnósticos', 'Configuración', 'Invitaciones', 'Ayuda']],
    ['CAMPERO', ['Inicio', 'Mapa', 'Alertas', 'Calendario', 'Animales', 'Apareamientos', 'Invitaciones', 'Ayuda']],
    ['ADMINISTRADOR', ['Establecimientos', 'Caravanas', 'Usuarios', 'Ayuda']],
    ['PENDIENTE', ['Invitaciones', 'Ayuda']],
  ])('%s ve solo sus secciones', (rol, esperados) => {
    montar({ rol });
    expect(enlaces()).toEqual(esperados);
  });

  it('en las páginas comunes empuja el contenido y recuerda si quedó cerrada', () => {
    const { unmount } = montar();
    expect(abierta()).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Contraer menú' }));
    expect(abierta()).toBe(false);
    unmount();
    montar();
    expect(abierta()).toBe(false);
  });

  it('en el mapa empieza como tira y flota: se cierra con Escape, afuera o al navegar', () => {
    const { container } = montar({ ruta: '/mapa' });
    expect(abierta()).toBe(false);
    const expandir = () => fireEvent.click(screen.getByRole('button', { name: 'Expandir menú' }));

    expandir();
    expect(abierta()).toBe(true);
    expect(container.querySelector('.sidebar-hueco')).toHaveClass('flota');
    fireEvent.keyDown(document, { key: 'Escape' });
    expect(abierta()).toBe(false);
    expect(screen.getByRole('button', { name: 'Expandir menú' })).toHaveFocus();

    expandir();
    fireEvent.click(container.querySelector('.sidebar-fondo')!);
    expect(abierta()).toBe(false);

    expandir();
    fireEvent.click(screen.getByRole('link', { name: 'Mapa' }));
    expect(abierta()).toBe(false);
    // Lo que pasa en el mapa no cambia lo elegido para el resto de las páginas
    expect(localStorage.getItem('vigia-sidebar-abierta')).toBeNull();
  });

  it('al tocar una sección queda marcada solo esa', () => {
    montar();
    fireEvent.click(screen.getByRole('link', { name: 'Calendario' }));
    expect([...menu().querySelectorAll('.sidebar-item.active')].map((a) => a.textContent)).toEqual(['Calendario']);
  });

  it('el nombre del ícono no queda pegado al pasar de la tira del mapa a una página con el menú abierto', async () => {
    montar({ ruta: '/mapa' });
    const animales = screen.getByRole('link', { name: 'Animales' });
    fireEvent.mouseOver(animales);
    expect(await screen.findByRole('tooltip')).toHaveTextContent('Animales');
    fireEvent.click(animales);
    expect(abierta()).toBe(true);
    await waitFor(() => expect(screen.queryByRole('tooltip')).not.toBeInTheDocument());
    // Y al volver a la tira no reaparece solo
    fireEvent.click(screen.getByRole('button', { name: 'Contraer menú' }));
    expect(screen.queryByRole('tooltip')).not.toBeInTheDocument();
  });

  it('cuenta las alertas pendientes sin cambiar el nombre del enlace', async () => {
    montar();
    await waitFor(() => expect(screen.getByRole('link', { name: 'Alertas' })).toHaveAccessibleDescription('13 alertas pendientes'));
  });

  it('en la configuración del establecimiento elegido marca solo Configuración', () => {
    montar({ ruta: '/establecimientos/7/configuracion' });
    expect(screen.getByRole('link', { name: 'Configuración' })).toHaveAttribute('aria-current', 'page');
    expect(screen.getByRole('link', { name: 'Establecimientos' })).not.toHaveAttribute('aria-current');
  });

  it.each(['/animales', '/mapa'])('cambia de establecimiento desde la lista, sin abrir la tira (%s)', (ruta) => {
    montar({ ruta });
    const estaba = abierta();
    fireEvent.click(screen.getByRole('button', { name: 'Establecimiento: La Esperanza. Cambiar' }));
    expect(screen.getByRole('button', { name: 'La Esperanza' })).toHaveAttribute('aria-current', 'true');
    fireEvent.click(screen.getByRole('button', { name: 'El Ombú' }));
    expect(useEstablecimientoStore.getState().selectedId).toBe(8);
    expect(screen.getByRole('button', { name: 'Establecimiento: El Ombú. Cambiar' })).toHaveAttribute('aria-expanded', 'false');
    expect(abierta()).toBe(estaba);
  });

  it.each(['/animales', '/mapa'])('con un solo establecimiento muestra el nombre, sin selector (%s)', (ruta) => {
    // Los inactivos no cuentan: no se pueden elegir
    const establecimientos = [ESTABLECIMIENTOS[0], { ...ESTABLECIMIENTOS[1], activo: false }];
    vi.mocked(getEstablecimientos).mockResolvedValue(establecimientos as never);
    useEstablecimientoStore.setState({ establecimientos });
    montar({ ruta });
    expect(within(menu()).getByText('La Esperanza')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^Establecimiento:/ })).not.toBeInTheDocument();
  });

  it('si falla la primera carga de establecimientos ofrece reintentar', async () => {
    vi.mocked(getEstablecimientos).mockRejectedValueOnce(new Error('sin red'));
    useEstablecimientoStore.setState({ establecimientos: [], selectedId: null, carga: 'cargando' });
    montar();
    fireEvent.click(await screen.findByRole('button', { name: /Reintentar/ }));
    expect(await screen.findByRole('button', { name: 'Establecimiento: La Esperanza. Cambiar' })).toBeInTheDocument();
  });

  it('en el celular muestra el establecimiento en la barra y el menú en un cajón', async () => {
    montar({ ancho: 390 });
    expect(screen.getByText('La Esperanza')).toBeVisible();
    expect(screen.queryByRole('navigation', { name: 'Menú principal' })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Abrir menú' }));
    expect(await screen.findByRole('dialog')).toContainElement(menu());
  });

  it('con una invitación pendiente la cuenta solo ofrece cerrar sesión', () => {
    montar({ rol: 'PENDIENTE' });
    fireEvent.click(screen.getByRole('button', { name: 'Mi cuenta' }));
    expect(screen.getByRole('button', { name: 'Cerrar sesión' })).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Mi Perfil' })).not.toBeInTheDocument();
  });
});
