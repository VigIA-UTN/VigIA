import { useEffect, useState, type ReactNode } from 'react';

/** Un texto: la barra mide lo que las letras (`letra`, el alto del renglón) y va al medio de `alto`, que suma el aire de alrededor. */
export const Linea = ({ ancho, alto = 21, letra = Math.min(alto, 21) }: { ancho: number | string; alto?: number; letra?: number }) => (
    <span className="esqueleto-hueso" style={{ width: ancho, height: letra * 0.64, marginBlock: (alto - letra * 0.64) / 2 }} />
);

/** Algo con cuerpo: mapa, gráfico, barra. Con `className`, la medida puede salir del CSS de la página. */
export const Bloque = ({ alto, ancho, className = '' }: { alto?: number; ancho?: number | string; className?: string }) => (
    <span className={`esqueleto-hueso ${className}`} style={{ width: ancho, height: alto }} />
);

// Lo saca el final de la animación de .esqueleto-saliendo; esto es por si no corre (movimiento reducido).
// Un reloj de 200 ms solo la cortaría en un equipo lento, donde empieza tarde.
const SALIDA_MAX_MS = 600;

/**
 * Primera carga de una página o sección: la forma de lo que va a aparecer, para que los datos no empujen todo al llegar.
 * Cuando llegan, queda un momento encima y se desvanece; lo de abajo ya se puede usar.
 *
 * Va siempre montado (si se desmonta al cargar, no hay transición), con el contenido al lado, en un contenedor de los dos solos:
 *
 *     <div>
 *         <Esqueleto cargando={q.isPending}>
 *             <Linea ancho="40%" />
 *             <Bloque alto={200} />
 *         </Esqueleto>
 *         {q.data && <Contenido datos={q.data} />}
 *     </div>
 *
 * Conviene usar adentro las mismas cards y grillas que el contenido, así se acomoda igual en cada ancho.
 * Para que no parpadee si los datos llegan enseguida: `conEsqueletoMinimo` (utils/esqueleto.ts).
 */
export default function Esqueleto({ cargando, children }: { cargando: boolean; children: ReactNode }) {
    const [visible, setVisible] = useState(cargando);
    if (cargando && !visible) setVisible(true);
    useEffect(() => {
        if (cargando) return;
        const fin = setTimeout(() => setVisible(false), SALIDA_MAX_MS);
        return () => clearTimeout(fin);
    }, [cargando]);
    if (!visible) return null;

    return (
        <div
            role="status"
            className={cargando ? undefined : 'esqueleto-saliendo'}
            aria-hidden={!cargando}
            inert={!cargando}
            onAnimationEnd={() => { if (!cargando) setVisible(false); }}
        >
            <span className="visually-hidden">Cargando…</span>
            {children}
        </div>
    );
}
