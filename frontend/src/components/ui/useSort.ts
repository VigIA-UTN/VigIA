import { useState } from 'react';

type Valor = string | number | boolean | null | undefined;

export interface Orden {
  campo: string | null;
  direccion: 'asc' | 'desc';
  alternar: (campo: string) => void;
}

/**
 * Orden de una tabla del lado del cliente: ascendente, descendente y sin orden (el original) en clics sucesivos.
 * `valores` define cómo leer una columna que no es un campo directo de la fila (p. ej. nombre + apellido).
 */
export function useSort<T>(filas: T[], valores: Record<string, (fila: T) => Valor> = {}): { ordenadas: T[]; orden: Orden } {
  const [{ campo, direccion }, setOrden] = useState<Pick<Orden, 'campo' | 'direccion'>>({ campo: null, direccion: 'asc' });

  const alternar = (nuevo: string) => setOrden((o) => {
    if (o.campo !== nuevo) return { campo: nuevo, direccion: 'asc' };
    return o.direccion === 'asc' ? { campo: nuevo, direccion: 'desc' } : { campo: null, direccion: 'asc' };
  });

  const leer = (fila: T, c: string) => (valores[c] ? valores[c](fila) : (fila as Record<string, Valor>)[c]) ?? '';
  const signo = direccion === 'asc' ? 1 : -1;
  const ordenadas = campo === null ? filas : [...filas].sort((a, b) => {
    const x = leer(a, campo);
    const y = leer(b, campo);
    if (x < y) return -signo;
    return x > y ? signo : 0;
  });

  return { ordenadas, orden: { campo, direccion, alternar } };
}
