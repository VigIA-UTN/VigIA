import { useLayoutEffect, useRef } from 'react';

const SUAVE = 'cubic-bezier(0.16, 1, 0.3, 1)';
const SALIDA_MS = 180;
const MOVER_MS = 320;
const RESALTE_MS = 1800;
const RESALTE = 'rgba(148, 193, 30, 0.28)'; // lima de la marca

interface Foto {
  contenedor: HTMLElement;
  contexto: string;
  ancho: number;
  alto: number;
  filas: Map<string, { el: HTMLElement; valor?: string; top: number; left: number; ancho: number }>;
}

/**
 * Muestra qué cambió en una lista cuando llegan datos nuevos: lo que se fue sale hacia la derecha, el resto ocupa su
 * lugar, y lo que llegó o cambió queda resaltado un momento.
 *
 * Devuelve el `ref` del contenedor (necesita `position: relative`). Cada hijo lleva `data-clave` y, si su contenido
 * puede cambiar, `data-valor`. Con otro `contexto` (otro lote, otra carga) es otra lista: no se anima.
 * Con movimiento reducido queda solo el resaltado.
 */
export function useListaAnimada<T extends HTMLElement>(contexto: string) {
  const ref = useRef<T>(null);
  const previa = useRef<Foto | null>(null);

  // Sin dependencias: compara lo que quedó en pantalla después de cada render.
  useLayoutEffect(() => {
    const contenedor = ref.current;
    const antes = previa.current;
    if (!contenedor || !contenedor.animate) { previa.current = null; return; }

    const filas: Foto['filas'] = new Map();
    contenedor.querySelectorAll<HTMLElement>(':scope > [data-clave]').forEach(el => {
      // offsetTop no cuenta las transformaciones: es el lugar final aunque la fila se esté moviendo
      filas.set(el.dataset.clave!, { el, valor: el.dataset.valor, top: el.offsetTop, left: el.offsetLeft, ancho: el.offsetWidth });
    });
    const mismasFilas = !!antes && [...filas.keys()].join() === [...antes.filas.keys()].join();
    // Un render cualquiera no corta el alto que se está animando; si las filas cambiaron, sigue desde el que se ve
    const animando = contenedor.getAnimations();
    const altoVisible = animando.length ? contenedor.offsetHeight : antes?.alto;
    if (!mismasFilas) animando.forEach(a => a.cancel());
    const alto = mismasFilas && animando.length ? antes!.alto : contenedor.offsetHeight;
    previa.current = { contenedor, contexto, ancho: contenedor.offsetWidth, alto, filas };
    if (!antes || antes.contenedor !== contenedor || antes.contexto !== contexto) return;

    for (const [clave, { el, valor }] of filas) {
      const anterior = antes.filas.get(clave);
      if (!anterior || anterior.valor !== valor) resaltar(el);
    }

    const reducido = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    // Si cambió el ancho, las posiciones de antes son de otra disposición
    if (mismasFilas || reducido || antes.ancho !== contenedor.offsetWidth) return;

    const salen = [...antes.filas].filter(([clave]) => !filas.has(clave));
    const delay = salen.length ? SALIDA_MS / 2 : 0;
    const mover = { duration: MOVER_MS, delay, easing: SUAVE, fill: 'backwards' as const };

    for (const [, { el, top, left, ancho }] of salen) {
      const copia = el.cloneNode(true) as HTMLElement;
      delete copia.dataset.clave;
      copia.inert = true;
      copia.setAttribute('aria-hidden', 'true');
      Object.assign(copia.style, { position: 'absolute', top: `${top}px`, left: `${left}px`, width: `${ancho}px`, margin: '0', pointerEvents: 'none' });
      contenedor.append(copia);
      const salida = copia.animate({ opacity: [1, 0], transform: ['none', 'translateX(24px)'] }, { duration: SALIDA_MS, easing: 'ease-in', fill: 'forwards' });
      salida.onfinish = salida.oncancel = () => copia.remove();
    }
    for (const [clave, { el, top }] of filas) {
      const anterior = antes.filas.get(clave);
      if (!anterior) {
        el.animate({ opacity: [0, 1] }, { ...mover, duration: 200 });
        continue;
      }
      // Si todavía venía moviéndose, sigue desde donde se la ve
      const enCurso = new DOMMatrix(getComputedStyle(el).transform).m42;
      const dy = anterior.top + enCurso - top;
      el.getAnimations().filter(a => a.id === 'mover').forEach(a => a.cancel());
      if (dy) el.animate({ transform: [`translateY(${dy}px)`, 'none'] }, { ...mover, id: 'mover' });
    }
    // Lo que sigue abajo de la lista acompaña, en vez de saltar
    contenedor.animate({ height: [`${altoVisible}px`, `${alto}px`] }, mover);
  });

  return ref;
}

function resaltar(el: HTMLElement) {
  const desde: Keyframe = { backgroundColor: RESALTE };
  // Las filas de una lista no tienen relleno a los costados: el color sobresale para no cortar justo en el texto
  if (el.tagName === 'LI') desde.boxShadow = `-8px 0 ${RESALTE}, 8px 0 ${RESALTE}`;
  el.animate([desde, { ...desde, offset: 0.35 }, {}], { duration: RESALTE_MS, easing: 'ease-out' });
}
