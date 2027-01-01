import { useEffect, useEffectEvent, type KeyboardEvent as TeclaReact, type RefObject } from 'react';
import { showConfirm } from '../store/dialogStore';

/** Salir del panel pierde lo escrito en sus campos de texto: si hay algo, pregunta. */
export const preguntarSiHayTexto = async (panel: HTMLElement | null) =>
  ![...panel?.querySelectorAll<HTMLTextAreaElement | HTMLInputElement>('textarea, input[type="text"]') ?? []].some((c) => c.value.trim())
  || showConfirm('Se pierde lo que escribiste.', {
    title: '¿Cerrar sin guardar?', confirmText: 'Cerrar', cancelText: 'Seguir editando', danger: true,
  });

/** Desde dónde se abrió el panel. Es uno solo: el formulario de intervención se abre desde un panel que ya se está cerrando. */
let origen: HTMLElement | null = null;

/**
 * Mientras hay un panel, el historial tiene una entrada de más: el botón Atrás del celular lo cierra en vez de salir de
 * la página. Es compartida: del detalle se pasa al formulario sin agregar otra.
 */
let abiertos = 0;
/** Se está sacando la entrada del historial: ese Atrás no es del usuario. */
let sacando = false;
const hayEntrada = () => !!window.history.state?.panel;
const agregarEntrada = () => window.history.pushState({ ...window.history.state, panel: true }, '');
/** Para irse a otra página desde un panel: reemplaza su entrada, así Atrás vuelve directo. */
export const opcionesSalida = () => ({ replace: hayEntrada() });

/**
 * Teclado de un panel lateral que tapa la página: al abrir recibe el foco, Tab da la vuelta adentro, Escape o Atrás
 * lo cierran y al irse devuelve el foco a donde estaba. Devuelve el `onKeyDown` del panel, que además lleva `tabIndex={-1}`.
 */
export function usePanelLateral(panelRef: RefObject<HTMLDivElement | null>, cerrar: () => void, cerrando: boolean) {
  useEffect(() => {
    const foco = document.activeElement;
    if (foco instanceof HTMLElement && foco !== document.body && !foco.closest('.panel-lateral')) origen = foco;
    panelRef.current?.focus({ preventScroll: true });
    return () => {
      // Si el foco ya está en otro lado (otra alerta, el formulario), se queda ahí.
      if (document.activeElement === document.body) origen?.focus({ preventScroll: true });
    };
  }, [panelRef]);

  useEffect(() => {
    abiertos++;
    if (!hayEntrada()) agregarEntrada();
    // Después: si en el mismo momento se abre otro panel, la entrada le sirve a ese.
    return () => {
      abiertos--;
      setTimeout(() => {
        if (abiertos || !hayEntrada()) return;
        sacando = true;
        window.addEventListener('popstate', () => {
          sacando = false;
          if (abiertos && !hayEntrada()) agregarEntrada();
        }, { once: true });
        window.history.back();
      });
    };
  }, []);

  const alVolver = useEffectEvent(() => {
    if (sacando || cerrando || hayEntrada()) return;
    agregarEntrada();
    if (!document.querySelector('.modal.show')) cerrar();
  });
  // Se registra una sola vez: el router también escucha popstate y redibuja antes, y cambiarla en ese momento la saltearía.
  useEffect(() => {
    const escuchar = () => alVolver();
    window.addEventListener('popstate', escuchar);
    return () => window.removeEventListener('popstate', escuchar);
  }, []);

  // En captura: se mira si hay un diálogo encima antes de que se cierre con el mismo Escape. Y no sigue: la pregunta que
  // abre `cerrar` lo recibiría y se cerraría sola.
  useEffect(() => {
    const alPresionar = (e: KeyboardEvent) => {
      if (e.key !== 'Escape' || cerrando || document.querySelector('.modal.show')) return;
      e.stopPropagation();
      cerrar();
    };
    document.addEventListener('keydown', alPresionar, true);
    return () => document.removeEventListener('keydown', alPresionar, true);
  });

  return (e: TeclaReact<HTMLDivElement>) => {
    // Los diálogos que abre el panel son portales: su Tab también llega acá.
    if (e.key !== 'Tab' || !e.currentTarget.contains(e.target as Node)) return;
    const paradas = [...e.currentTarget.querySelectorAll<HTMLElement>(
      'a[href], button:not(:disabled), input:not(:disabled), select:not(:disabled), textarea:not(:disabled), [tabindex="0"]',
    )];
    const [primera, ultima] = [paradas[0], paradas[paradas.length - 1]];
    const enBorde = e.shiftKey ? [primera, e.currentTarget] : [ultima];
    if (enBorde.includes(document.activeElement as HTMLElement)) {
      e.preventDefault();
      (e.shiftKey ? ultima : primera).focus();
    }
  };
}
