import { isAxiosError } from 'axios';

/**
 * El texto de un error del backend. AnimalController responde los 400 con texto plano; GlobalExceptionHandler, con un
 * JSON que trae `message`.
 */
export function mensajeDeError(err: unknown, porDefecto: string): string {
  if (isAxiosError(err) && !err.response) return 'Sin conexión con VigIA. Probá de nuevo cuando tengas señal.';
  const respuesta = (err as { response?: { status?: number; data?: unknown } } | null)?.response;
  // Un 500 es una falla que el backend no previó: su texto ("Error interno del servidor") no ayuda a quien usa la app.
  if (respuesta?.status === 500) return porDefecto;
  const data = respuesta?.data;
  // Un proxy caído responde una página HTML: no es un mensaje para mostrar.
  if (typeof data === 'string') return data.trim().startsWith('<') ? porDefecto : data.trim() || porDefecto;
  const message = (data as { message?: unknown } | null | undefined)?.message;
  return typeof message === 'string' && message ? message : porDefecto;
}
