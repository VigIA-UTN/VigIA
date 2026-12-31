import type { ReactNode } from 'react';
import type { Orden } from './useSort';

interface Props {
  campo: string;
  orden: Orden;
  /** `text-center` centra el título; `col-mobile-hide` funciona como en cualquier `th`. */
  className?: string;
  children: ReactNode;
}

/** Encabezado que ordena la tabla. Se usa con `useSort`. */
export default function SortableTh({ campo, orden, className, children }: Props) {
  const activo = orden.campo === campo;
  const asc = orden.direccion === 'asc';
  return (
    <th className={className} aria-sort={!activo ? 'none' : asc ? 'ascending' : 'descending'}>
      <button type="button" className="th-orden" onClick={() => orden.alternar(campo)}>
        {children}
        <span className="th-orden-flecha" aria-hidden="true">{activo && (asc ? '↑' : '↓')}</span>
      </button>
    </th>
  );
}
