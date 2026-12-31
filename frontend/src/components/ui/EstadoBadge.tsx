import type { ReactNode } from 'react';

type Tono = 'navy' | 'verde' | 'ambar' | 'rojo' | 'gris';

/** Estado de una fila (activo, vinculada, pendiente...). `pill` le agrega fondo y borde. */
export default function EstadoBadge({ tono, pill, children }: { tono: Tono; pill?: boolean; children: ReactNode }) {
  return <span className={`estado-badge estado-badge--${tono}${pill ? ' estado-badge--pill' : ''}`}>{children}</span>;
}
