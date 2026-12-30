import axiosClient from './axiosClient';

/** La conexión del usuario con su propio Google Calendar. Los tokens quedan en el servidor. */
export interface EstadoGoogle {
  /** RECONECTAR: el permiso venció o lo quitaron desde Google. */
  estado: 'NO_DISPONIBLE' | 'DESCONECTADO' | 'CONECTADO' | 'RECONECTAR';
  email: string | null;
  /** Los eventos del establecimiento se copian a Google. */
  envioActivo: boolean;
  /** Los eventos personales de Google se ven en VigIA. */
  lecturaActiva: boolean;
}

export type OpcionesGoogle = Pick<EstadoGoogle, 'envioActivo' | 'lecturaActiva'>;

/** Evento del Google Calendar del usuario: lo ve solo él y no se guarda en ningún lado, tampoco en el navegador. */
export interface EventoPersonal {
  titulo: string;
  /** 'YYYY-MM-DD'; los de varios días vienen una vez por día. */
  fecha: string;
  /** 'HH:mm'; null es todo el día. */
  hora: string | null;
}

export async function getEstadoGoogle(): Promise<EstadoGoogle> {
  const response = await axiosClient.get<EstadoGoogle>('/google-calendar');
  return response.data;
}

/** La dirección de Google donde se autoriza el acceso. Se sigue con `irAGoogle`. */
export async function pedirAutorizacionGoogle(): Promise<string> {
  const response = await axiosClient.post<{ url: string }>('/google-calendar/autorizacion', {});
  return response.data.url;
}

export async function conectarGoogle(code: string, state: string): Promise<EstadoGoogle> {
  const response = await axiosClient.post<EstadoGoogle>('/google-calendar/conexion', { code, state });
  return response.data;
}

/** Con `autorizacionUrl`, leer pide un permiso que falta: `lecturaActiva` sigue en false hasta volver de Google. */
export async function cambiarOpcionesGoogle(
  cambio: Partial<OpcionesGoogle>,
): Promise<EstadoGoogle & { autorizacionUrl: string | null }> {
  const response = await axiosClient.patch<EstadoGoogle & { autorizacionUrl: string | null }>('/google-calendar', cambio);
  return response.data;
}

/** Devuelve si se eliminaron los calendarios de VigIA: con false, puede quedar alguno en la cuenta de Google. */
export async function desconectarGoogle(): Promise<boolean> {
  const response = await axiosClient.delete<{ calendariosEliminados: boolean }>('/google-calendar');
  return response.data.calendariosEliminados;
}

/** Responde 409 si el permiso ya no sirve: el estado pasó a RECONECTAR. */
export async function getEventosPersonales(desde: string, hasta: string): Promise<EventoPersonal[]> {
  const response = await axiosClient.get<EventoPersonal[]>('/google-calendar/eventos', { params: { desde, hasta } });
  return response.data;
}

const STATE_GOOGLE = 'vigia-google-state';

/**
 * El `state` con el que esta pestaña fue a Google, o null. Sirve una sola vez. Si no es el que vuelve, la conexión no
 * empezó acá: puede ser un enlace armado para conectar la cuenta de quien lo abre con el usuario de otro.
 */
export function tomarStateDeGoogle(): string | null {
  const state = sessionStorage.getItem(STATE_GOOGLE);
  sessionStorage.removeItem(STATE_GOOGLE);
  return state;
}

/** Va a Google en esta misma pestaña. En desarrollo acepta también un Google de mentira, local. */
export function irAGoogle(url: string): void {
  const { origin, protocol, hostname, searchParams } = new URL(url);
  const local = import.meta.env.DEV && /^https?:$/.test(protocol)
    && (hostname === 'localhost' || origin === window.location.origin);
  if (origin !== 'https://accounts.google.com' && !local) throw new Error('La dirección no es de Google.');
  // Sin `state` queda vacío, que no coincide con nada: la vuelta se rechaza.
  sessionStorage.setItem(STATE_GOOGLE, searchParams.get('state') ?? '');
  window.location.assign(url);
}
