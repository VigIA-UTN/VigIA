import type { ReactNode } from 'react';

/** Fila única de una tabla que está cargando, falló o no tiene datos. */
export default function TableMessage({ colSpan, error, children }: { colSpan: number; error?: boolean; children: ReactNode }) {
  return (
    <tr>
      <td colSpan={colSpan} className={`text-center py-4 ${error ? 'text-danger' : 'text-muted'}`}>{children}</td>
    </tr>
  );
}
