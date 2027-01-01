import { expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import AlertDetailSidebar from './AlertDetailSidebar';
import DialogHost from './DialogHost';
import { getAlertaDetalle, getVentanaInseminacion, updateAlertaEstado, type AlertaDetalleResponse, type AlertaResponse } from '../api/alertaApi';
import { useAuthStore } from '../store/authStore';
import { useEstablecimientoStore } from '../store/establecimientoStore';

vi.mock('../api/alertaApi', async (original) => ({
  ...(await original<typeof import('../api/alertaApi')>()), getAlertaDetalle: vi.fn(), updateAlertaEstado: vi.fn(), getVentanaInseminacion: vi.fn(),
}));
// Sin esto pide los diagnósticos de verdad: con un backend levantado, el 401 cierra la sesión en medio de otro test.
vi.mock('../api/diagnosticoApi', async (original) => ({
  ...(await original<typeof import('../api/diagnosticoApi')>()), getDiagnosticos: async () => [],
}));
vi.mock('../hooks/useAlertasStream', () => ({ useAlertasStream: vi.fn() }));

const alerta = {
  id: 9, tipo: 'ANESTRO', animalId: 5, animalIdentificador: 'B-103', estado: 'PENDIENTE', tsGeneracion: '2026-12-31T15:05:00', accionRecomendada: '',
} as AlertaResponse;

it('si falla el detalle deja reintentar', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {});
  useEstablecimientoStore.setState({ selectedId: 7 });
  vi.mocked(getAlertaDetalle).mockRejectedValueOnce(new Error('sin red')).mockResolvedValue({
    animalAlias: 'Lucero', animalCaravanaOficial: 'B-103', tsGeneracion: alerta.tsGeneracion, estadoActual: 'PENDIENTE', datoDisparador: 'ANESTRO',
  } as unknown as AlertaDetalleResponse);
  render(<MemoryRouter><AlertDetailSidebar alerta={alerta} onClose={vi.fn()} onActionComplete={vi.fn()} /></MemoryRouter>);

  expect(screen.getByRole('heading', { name: '#B-103' })).toBeInTheDocument();
  fireEvent.click(await screen.findByRole('button', { name: 'Reintentar' }));

  expect(await screen.findByRole('heading', { name: 'Lucero' })).toBeInTheDocument();
  expect(screen.getByText('Detectado el 31/12/2026 a las 15:05')).toBeInTheDocument();
});

it('mientras no hay detalle usa el nombre que le pasó la pantalla', async () => {
  useEstablecimientoStore.setState({ selectedId: 7 });
  vi.mocked(getAlertaDetalle).mockRejectedValueOnce(new Error('sin red'));
  render(<MemoryRouter><AlertDetailSidebar alerta={alerta} alias="Manchada" onClose={vi.fn()} onActionComplete={vi.fn()} /></MemoryRouter>);

  await screen.findByRole('button', { name: 'Reintentar' });
  expect(screen.getByRole('heading', { name: 'Manchada' })).toBeInTheDocument();
  expect(screen.getByText('#B-103')).toBeInTheDocument();
});

it('al guardar, los botones conservan su texto y solo el presionado gira', async () => {
  await abrir(detalleDe(null));
  vi.mocked(updateAlertaEstado).mockReturnValue(new Promise(() => {}));
  const confirmar = screen.getByRole('button', { name: 'Confirmar anestro' });

  fireEvent.click(confirmar);

  expect(confirmar.querySelector('.spinner-border')).not.toBeNull();
  const descartar = screen.getByRole('button', { name: 'Descartar alerta' });
  // Sin `disabled`, que le sacaría el foco al teclado; otra presión no hace nada.
  expect(descartar).toHaveAttribute('aria-disabled', 'true');
  fireEvent.click(descartar);
  expect(updateAlertaEstado).toHaveBeenCalledTimes(1);
  expect(descartar.querySelector('.spinner-border')).toBeNull();
});

const detalleDe = (nota: string | null, estadoActual = 'PENDIENTE') => ({
  animalAlias: 'Lucero', animalCaravanaOficial: 'B-103', tsGeneracion: alerta.tsGeneracion, estadoActual, datoDisparador: 'ANESTRO', nota,
} as unknown as AlertaDetalleResponse);

const abrir = async (detalle: AlertaDetalleResponse, inicial = alerta, rol: 'PRODUCTOR' | 'VETERINARIO' = 'PRODUCTOR') => {
  vi.clearAllMocks();
  useAuthStore.setState({ rol });
  useEstablecimientoStore.setState({ selectedId: 7 });
  vi.mocked(getAlertaDetalle).mockResolvedValue(detalle);
  const [onClose, onActionComplete] = [vi.fn(), vi.fn()];
  const vista = (a: AlertaResponse) => (
    <MemoryRouter><AlertDetailSidebar alerta={a} onClose={onClose} onActionComplete={onActionComplete} /><DialogHost /></MemoryRouter>
  );
  const { rerender } = render(vista(inicial));
  await screen.findByRole('heading', { name: 'Lucero' });
  return { onClose, onActionComplete, cambiarA: (a: AlertaResponse) => rerender(vista(a)) };
};

it('descartar pide confirmación y guarda la nota', async () => {
  vi.mocked(updateAlertaEstado).mockResolvedValue(undefined as never);
  await abrir(detalleDe(null));
  fireEvent.change(await screen.findByLabelText('Notas'), { target: { value: 'Error de lectura' } });

  fireEvent.click(screen.getByRole('button', { name: 'Descartar alerta' }));
  expect(await screen.findByText(/No se puede deshacer/)).toBeInTheDocument();
  expect(updateAlertaEstado).not.toHaveBeenCalled();

  fireEvent.click(screen.getByRole('button', { name: 'Descartar' }));
  await waitFor(() => expect(updateAlertaEstado).toHaveBeenCalledWith(9, 'DESCARTADA', 'Error de lectura'));
  expect(screen.getByRole('status')).toHaveTextContent('Alerta de Lucero descartada');
});

it('la nota no pasa a otra alerta y guardar la anterior no cierra la nueva', async () => {
  let guardar = () => {};
  vi.mocked(updateAlertaEstado).mockReturnValue(new Promise(r => { guardar = () => r(undefined as never); }));
  const { onClose, onActionComplete, cambiarA } = await abrir(detalleDe(null));
  fireEvent.change(await screen.findByLabelText('Notas'), { target: { value: 'De la primera' } });
  fireEvent.click(screen.getByRole('button', { name: 'Confirmar anestro' }));

  cambiarA({ ...alerta, id: 10 });
  expect(await screen.findByLabelText('Notas')).toHaveValue('');
  guardar();
  await waitFor(() => expect(onActionComplete).toHaveBeenCalledWith(9, 'CONFIRMADA'));
  await new Promise(r => setTimeout(r, 350));
  expect(onClose).not.toHaveBeenCalled();
});

it('después de resolver ofrece la siguiente', async () => {
  const alPresionar = vi.fn();
  vi.mocked(updateAlertaEstado).mockResolvedValue(undefined as never);
  vi.mocked(getAlertaDetalle).mockResolvedValue(detalleDe(null));
  useAuthStore.setState({ rol: 'PRODUCTOR' });
  render(<MemoryRouter><AlertDetailSidebar alerta={alerta} onClose={vi.fn()} onActionComplete={vi.fn()} siguiente={{ texto: 'Siguiente: Pampa', alPresionar }} /><DialogHost /></MemoryRouter>);
  fireEvent.click(await screen.findByRole('button', { name: 'Confirmar anestro' }));

  const siguiente = await screen.findByRole('button', { name: 'Siguiente: Pampa' });
  expect(siguiente).toHaveFocus();
  fireEvent.click(siguiente);
  expect(alPresionar).toHaveBeenCalled();
  expect(siguiente).not.toBeInTheDocument();
});

it('una alerta resuelta muestra su nota y no deja escribir otra', async () => {
  await abrir(detalleDe('Se revisó en la manga', 'CONFIRMADA'));
  expect(await screen.findByText('Se revisó en la manga')).toBeInTheDocument();
  expect(screen.queryByLabelText('Notas')).not.toBeInTheDocument();
});

it('Tab da la vuelta dentro del panel y Escape lo cierra aunque el foco esté afuera', async () => {
  const { onClose } = await abrir(detalleDe(null));
  const ultimo = await screen.findByRole('button', { name: 'Confirmar anestro' });
  ultimo.focus();
  fireEvent.keyDown(ultimo, { key: 'Tab' });
  expect(screen.getByRole('button', { name: 'Cerrar detalle' })).toHaveFocus();

  fireEvent.keyDown(document.body, { key: 'Escape' });
  await waitFor(() => expect(onClose).toHaveBeenCalled());
});

it('Atrás cierra el panel en vez de salir de la página', async () => {
  const { onClose } = await abrir(detalleDe(null));
  expect(window.history.state?.panel).toBe(true);

  act(() => { window.history.replaceState(null, ''); window.dispatchEvent(new PopStateEvent('popstate')); });
  await waitFor(() => expect(onClose).toHaveBeenCalled());
});

it('sin conexión lo dice, y aclara que la nota sigue', async () => {
  vi.mocked(updateAlertaEstado).mockRejectedValue({ isAxiosError: true, code: 'ERR_NETWORK' });
  vi.spyOn(console, 'error').mockImplementation(() => {});
  await abrir(detalleDe(null));
  fireEvent.change(await screen.findByLabelText('Notas'), { target: { value: 'Renga' } });
  fireEvent.click(screen.getByRole('button', { name: 'Confirmar anestro' }));
  expect(await screen.findByText(/Sin conexión con VigIA.*Tu nota sigue acá/)).toBeInTheDocument();
});

it('al confirmar una alerta sanitaria el veterinario pasa al diagnóstico', async () => {
  vi.mocked(updateAlertaEstado).mockResolvedValue(undefined as never);
  await abrir({ ...detalleDe(null), datoDisparador: 'SALUD' }, { ...alerta, tipo: 'SALUD' } as AlertaResponse, 'VETERINARIO');
  fireEvent.click(await screen.findByRole('button', { name: /^Confirmar/ }));
  await waitFor(() => expect(document.activeElement?.tagName).toBe('TEXTAREA'));
  expect(screen.getByText(/confirmada\. Cargá el diagnóstico\./)).toBeInTheDocument();
});

const celo = { ...alerta, tipo: 'CELO', severidad: 'MEDIA' } as AlertaResponse;

it('si falla el contador lo dice y deja reintentar, con el umbral que manda el backend', async () => {
  vi.mocked(getVentanaInseminacion).mockRejectedValueOnce(new Error('sin red')).mockResolvedValue({
    estado: 'ACTIVA', tiempoRestanteSegundos: 9000, porcentajeTranscurrido: 80, proximaAVencer: true, horasPorVencer: 3,
  });
  await abrir({ ...detalleDe(null), datoDisparador: 'CELO' }, celo);

  // Sin fechas en el detalle, la ventana va de 6 a 24 h después de la detección (15:05).
  expect(await screen.findByText('21:05')).toBeInTheDocument();
  expect(await screen.findByText('No pudimos calcular el tiempo restante.')).toBeInTheDocument();
  fireEvent.click(screen.getByRole('button', { name: 'Reintentar' }));
  expect(await screen.findByText('Menos de 3 horas — actuar con urgencia')).toBeInTheDocument();
});

it('mientras carga una alerta sanitaria muestra la severidad que ya trae, no "ALTO"', () => {
  vi.mocked(getAlertaDetalle).mockReturnValue(new Promise(() => {}));
  render(<MemoryRouter><AlertDetailSidebar alerta={{ ...alerta, tipo: 'SALUD', severidad: 'MEDIA' } as AlertaResponse} onClose={vi.fn()} onActionComplete={vi.fn()} /></MemoryRouter>);
  expect(screen.getByText('MEDIA')).toBeInTheDocument();
  expect(screen.queryByText(/ALT/)).not.toBeInTheDocument();
});

it('una salida de perímetro sin lote no muestra la raza en su lugar y abre el mapa en el animal', async () => {
  await abrir({ ...detalleDe(null), datoDisparador: 'FUERA_DE_PERIMETRO', animalRaza: 'Angus' }, { ...alerta, tipo: 'FUERA_DE_PERIMETRO' });
  expect(await screen.findByText('Sin lote')).toBeInTheDocument();
  expect(screen.getByRole('link', { name: 'Ver en el mapa' })).toHaveAttribute('href', '/mapa?animal=5');
});

it('con una nota escrita, cerrar o irse a la ficha pregunta antes', async () => {
  const { onClose } = await abrir(detalleDe(null));
  fireEvent.change(await screen.findByLabelText('Notas'), { target: { value: 'Renga de una pata' } });

  fireEvent.click(screen.getByRole('button', { name: 'Ver ficha del animal' }));
  const seguir = await screen.findByRole('button', { name: 'Seguir editando' });
  await waitFor(() => expect(seguir).toHaveFocus());
  fireEvent.click(seguir);
  await waitFor(() => expect(screen.queryByText('¿Cerrar sin guardar?')).not.toBeInTheDocument());
  expect(screen.getByLabelText('Notas')).toHaveValue('Renga de una pata');
  expect(onClose).not.toHaveBeenCalled();
});

it('en un celo el contador va antes que el motivo, y la barra marca la hora actual', async () => {
  vi.mocked(getVentanaInseminacion).mockResolvedValue({
    estado: 'ACTIVA', tiempoRestanteSegundos: 9 * 3600, porcentajeTranscurrido: 50, proximaAVencer: false, horasPorVencer: 3,
  });
  await abrir({ ...detalleDe(null), datoDisparador: 'CELO' }, celo);

  const contador = await screen.findByText('Tiempo restante en ventana óptima');
  expect(contador.compareDocumentPosition(screen.getByText('Dato de origen'))).toBe(Node.DOCUMENT_POSITION_FOLLOWING);
  // Ventana de 18 h con 9 por delante: la mitad de la barra.
  expect(parseFloat(screen.getByText('Ahora').style.left)).toBeCloseTo(50, 0);
});

it('al campero le dice a quién avisar en una alerta sanitaria', async () => {
  useAuthStore.setState({ rol: 'CAMPERO' });
  useEstablecimientoStore.setState({ selectedId: 7 });
  vi.mocked(getAlertaDetalle).mockResolvedValue({ ...detalleDe(null), datoDisparador: 'SALUD' });
  render(<MemoryRouter><AlertDetailSidebar alerta={{ ...alerta, tipo: 'SALUD' } as AlertaResponse} onClose={vi.fn()} onActionComplete={vi.fn()} /></MemoryRouter>);
  expect(await screen.findByText(/Avisar al productor o al veterinario/)).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: 'Confirmar alerta' })).not.toBeInTheDocument();
});
