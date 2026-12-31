/**
 * El texto de un error del backend. AnimalController responde los 400 con texto plano; GlobalExceptionHandler, con un
 * JSON que trae `message`.
 */
export function mensajeDeError(err: unknown, porDefecto: string): string {
  const data = (err as { response?: { data?: unknown } } | null)?.response?.data;
  // Un proxy caído responde una página HTML: no es un mensaje para mostrar.
  if (typeof data === 'string') return data.trim().startsWith('<') ? porDefecto : data.trim() || porDefecto;
  const message = (data as { message?: unknown } | null | undefined)?.message;
  return typeof message === 'string' && message ? message : porDefecto;
}
