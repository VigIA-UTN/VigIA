import { beforeEach, expect, it, vi } from 'vitest';
import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, useLocation } from 'react-router-dom';
import AlertasPage from './AlertasPage';
import { getAlertas } from '../api/alertaApi';
import { getRodeoLotes } from '../api/rodeoLotesApi';
import { useEstablecimientoStore } from '../store/establecimientoStore';

vi.mock('../hooks/useAlertasStream', () => ({ useAlertasStream: vi.fn() }));
vi.mock('../api/rodeoLotesApi', () => ({ getRodeoLotes: vi.fn() }));
vi.mock('../api/alertaApi', async (original) => ({
  ...(await original<typeof import('../api/alertaApi')>()), getAlertas: vi.fn(async () => []),
}));

const Url = () => <output data-testid="url">{useLocation().search}</output>;
const pedido = (establecimiento: number, lote?: number) => [establecimiento, undefined, undefined, 'PENDIENTE', lote];

beforeEach(() => {
  vi.clearAllMocks();
  useEstablecimientoStore.setState({ selectedId: 7 });
  vi.mocked(getRodeoLotes).mockResolvedValue([{ id: 70, nombre: 'Secas', activo: true }] as Awaited<ReturnType<typeof getRodeoLotes>>);
  render(<MemoryRouter initialEntries={['/alertas?lote=70']}><AlertasPage /><Url /></MemoryRouter>);
});

it('filtra por el lote de la URL y se puede quitar', async () => {
  const chip = await screen.findByRole('button', { name: /Lote: Secas/ });
  expect(getAlertas).toHaveBeenLastCalledWith(...pedido(7, 70));

  fireEvent.click(chip);

  await waitFor(() => expect(getAlertas).toHaveBeenLastCalledWith(...pedido(7)));
  expect(screen.queryByRole('button', { name: /Lote:/ })).not.toBeInTheDocument();
});

it('al cambiar de establecimiento descarta el lote', async () => {
  await screen.findByRole('button', { name: /Lote: Secas/ });

  act(() => useEstablecimientoStore.setState({ selectedId: 8 }));

  await waitFor(() => expect(getAlertas).toHaveBeenLastCalledWith(...pedido(8)));
  expect(getAlertas).not.toHaveBeenCalledWith(...pedido(8, 70));
  expect(screen.getByTestId('url')).toHaveTextContent(/^$/);
});

it('el tipo llega en la URL y la fila muestra el nombre antes que la caravana', async () => {
  vi.mocked(getAlertas).mockResolvedValue([
    { id: 1, tipo: 'SALUD', animalId: 5, animalIdentificador: 'B-103', animalAlias: 'Lucero', estado: 'PENDIENTE', tsGeneracion: '2026-12-31T15:05:00', accionRecomendada: '' },
  ]);
  cleanup();
  render(<MemoryRouter initialEntries={['/alertas?lote=70&tipo=SALUD']}><AlertasPage /><Url /></MemoryRouter>);

  expect(await screen.findByRole('cell', { name: /^Lucero ?#B-103$/ })).toBeInTheDocument();
  expect(getAlertas).toHaveBeenLastCalledWith(7, 'SALUD', undefined, 'PENDIENTE', 70);

  fireEvent.click(await screen.findByRole('button', { name: /Lote: Secas/ }));
  await waitFor(() => expect(screen.getByTestId('url')).toHaveTextContent('?tipo=SALUD'));
});
