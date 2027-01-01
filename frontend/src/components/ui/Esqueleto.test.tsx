import { act, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { conEsqueletoMinimo } from '../../utils/esqueleto';
import Esqueleto, { Bloque } from './Esqueleto';

beforeEach(() => { vi.useFakeTimers(); });
afterEach(() => { vi.useRealTimers(); });

const ver = (cargando: boolean) => <Esqueleto cargando={cargando}><Bloque alto={10} /></Esqueleto>;

describe('Esqueleto', () => {
  it('al llegar los datos deja de anunciarse y se va cuando termina de desvanecerse', () => {
    const { container, rerender } = render(ver(true));
    expect(screen.getByRole('status')).toHaveTextContent('Cargando…');

    rerender(ver(false));
    const saliendo = container.querySelector('.esqueleto-saliendo')!;
    expect(saliendo).toHaveAttribute('inert');
    // jsdom no tiene AnimationEvent y ahí React escucha el nombre con prefijo
    fireEvent(saliendo, new Event('webkitAnimationEnd', { bubbles: true }));
    expect(container).toBeEmptyDOMElement();

    rerender(ver(true));
    expect(screen.getByRole('status')).toBeInTheDocument();
  });

  it('sin animación se va igual', () => {
    const { container, rerender } = render(ver(true));
    rerender(ver(false));
    act(() => { vi.advanceTimersByTime(600); });
    expect(container).toBeEmptyDOMElement();
  });
});

describe('conEsqueletoMinimo', () => {
  it('espera 250 ms solo si todavía no hay datos', async () => {
    const listo = vi.fn();
    void conEsqueletoMinimo(Promise.resolve('a')).then(listo);
    await vi.advanceTimersByTimeAsync(249);
    expect(listo).not.toHaveBeenCalled();
    await vi.advanceTimersByTimeAsync(1);
    expect(listo).toHaveBeenCalledWith('a');

    await expect(conEsqueletoMinimo(Promise.resolve('b'), true)).resolves.toBe('b');
  });
});
