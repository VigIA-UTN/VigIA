import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { render } from '@testing-library/react';
import { useListaAnimada } from './useListaAnimada';

function Lista({ filas, contexto = 'a' }: { filas: [string, string][]; contexto?: string }) {
  const ref = useListaAnimada<HTMLUListElement>(contexto);
  return <ul ref={ref}>{filas.map(([clave, valor]) => <li key={clave} data-clave={clave} data-valor={valor}>{clave}</li>)}</ul>;
}

/** Textos de los elementos que se animaron con un color de fondo. */
let resaltados: (string | null)[];
let reducido: boolean;
beforeEach(() => {
  resaltados = [];
  reducido = false;
  vi.stubGlobal('matchMedia', () => ({ matches: reducido }));
  vi.stubGlobal('DOMMatrix', class { m42 = 0; });
  Element.prototype.getAnimations = () => [];
  Element.prototype.animate = function (this: Element, k) {
    if (Array.isArray(k) && k[0].backgroundColor) resaltados.push(this.textContent);
    return {} as Animation;
  };
});
afterEach(() => {
  vi.unstubAllGlobals();
  delete (Element.prototype as Partial<Element>).animate;
  delete (Element.prototype as Partial<Element>).getAnimations;
});

it('resalta lo que llegó o cambió, y no la primera carga ni otro contexto', () => {
  const { rerender } = render(<Lista filas={[['uno', '1'], ['dos', '1']]} />);
  expect(resaltados).toEqual([]);

  rerender(<Lista filas={[['tres', '1'], ['uno', '2'], ['dos', '1']]} />);
  expect(resaltados).toEqual(['tres', 'uno']);

  rerender(<Lista filas={[['cuatro', '1']]} contexto="b" />);
  expect(resaltados).toEqual(['tres', 'uno']);
});

it('lo que se fue sale como una copia que no se anuncia ni se toca; con movimiento reducido, no', () => {
  const { container, rerender } = render(<Lista filas={[['uno', '1'], ['dos', '1'], ['tres', '1']]} />);
  rerender(<Lista filas={[['dos', '1'], ['tres', '1']]} />);
  const copia = container.querySelector('li:not([data-clave])');
  expect(copia).toHaveTextContent('uno');
  expect(copia).toHaveAttribute('aria-hidden', 'true');

  reducido = true;
  rerender(<Lista filas={[['tres', '1']]} />);
  expect(container.querySelectorAll('li:not([data-clave])')).toHaveLength(1);
});
