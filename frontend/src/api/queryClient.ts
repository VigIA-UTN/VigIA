import { QueryClient } from '@tanstack/react-query';

/**
 * Consultas al backend con React Query (por ahora, el Dashboard).
 * - `gcTime: 0`: lo que ninguna pantalla usa se descarta, así no quedan datos de otra sesión en memoria.
 * - `retry: false`: el error se muestra enseguida, con un botón para reintentar.
 * - `staleTime`: al volver a la ventana se pide de nuevo solo si pasó más de un minuto.
 */
export const queryClient = new QueryClient({
  defaultOptions: { queries: { gcTime: 0, retry: false, staleTime: 60_000 } },
});
