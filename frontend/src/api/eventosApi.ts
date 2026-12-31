import axiosClient from './axiosClient';

export type TipoEvento = 'REPRODUCTIVO' | 'SANITARIO' | 'MANEJO';

/** Evento compartido con todo el establecimiento. Fecha y hora son locales: no pasarlas por `new Date(iso)`. */
export interface Evento {
  id: number;
  establecimientoId: number;
  titulo: string;
  /** 'YYYY-MM-DD' */
  fecha: string;
  /** 'HH:mm'; null es todo el día. */
  hora: string | null;
  tipo: TipoEvento;
  lugar: string | null;
  descripcion: string | null;
  /** Se devuelve tal cual al editar: si otro lo cambió mientras tanto, la API responde 409. */
  version: number;
  puedeEditar: boolean;
}

export type EventoDatos = Pick<Evento, 'titulo' | 'fecha' | 'hora' | 'tipo' | 'lugar' | 'descripcion'>;

/** Los del establecimiento entre `desde` y `hasta` ('YYYY-MM-DD', incluidos, hasta 366 días), por fecha y hora. */
export async function getEventos(establecimientoId: number, desde: string, hasta: string): Promise<Evento[]> {
  const response = await axiosClient.get<Evento[]>(
    `/establecimientos/${establecimientoId}/eventos`, { params: { desde, hasta } });
  return response.data;
}

export async function crearEvento(establecimientoId: number, data: EventoDatos): Promise<Evento> {
  const response = await axiosClient.post<Evento>(`/establecimientos/${establecimientoId}/eventos`, data);
  return response.data;
}

export async function editarEvento(id: number, data: EventoDatos & { version: number }): Promise<Evento> {
  const response = await axiosClient.put<Evento>(`/eventos/${id}`, data);
  return response.data;
}

export async function eliminarEvento(id: number): Promise<void> {
  await axiosClient.delete(`/eventos/${id}`);
}
