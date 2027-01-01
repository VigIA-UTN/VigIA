import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { act, renderHook } from '@testing-library/react';
import { suscribirAlertas, type SuscriptorAlertas } from '../api/alertaStream';
import { useAlertasStream } from './useAlertasStream';

vi.mock('../api/alertaStream', () => ({ suscribirAlertas: vi.fn() }));

beforeEach(() => vi.useFakeTimers());
afterEach(() => vi.useRealTimers());

it('avisa un corte largo, no uno corto, y al volver pide los datos', () => {
  let suscriptor!: SuscriptorAlertas;
  vi.mocked(suscribirAlertas).mockImplementation((_id, _token, s) => { suscriptor = s; return () => {}; });
  const onReconectado = vi.fn();
  const { result } = renderHook(() => useAlertasStream(1, vi.fn(), onReconectado));
  const estado = (enVivo: boolean) => act(() => suscriptor.onEstado?.(enVivo));

  estado(true);
  expect(onReconectado).not.toHaveBeenCalled();

  // El navegador reintenta cada pocos segundos: cada intento fallido no reinicia la espera.
  estado(false);
  act(() => vi.advanceTimersByTime(6000));
  estado(false);
  expect(result.current).toBe(false);
  act(() => vi.advanceTimersByTime(6000));
  expect(result.current).toBe(true);

  // Con la conexión cerrada por el servidor, cada minuto abre otra.
  act(() => vi.advanceTimersByTime(60_000));
  expect(suscribirAlertas).toHaveBeenCalledTimes(2);
  estado(true);
  expect(result.current).toBe(false);
  expect(onReconectado).toHaveBeenCalledTimes(1);
});
