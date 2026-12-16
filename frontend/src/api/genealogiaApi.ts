import axiosClient from './axiosClient';
import type { AnimalResponse, Sexo } from './animalesApi';

/** Un individuo del pedigrí: un progenitor en la ficha, o una opción del selector de madre/padre. */
export interface IndividuoResumen {
  individuoId: number;
  /** Null en un registro externo (toro de IA, ancestro que nunca estuvo en el campo). */
  animalId: number | null;
  nombre: string;
  sexo: Sexo | null;
  /** False si el animal está dado de baja; null en los externos. */
  activo: boolean | null;
}

/** Los posibles progenitores del establecimiento, con las bajas incluidas. */
export async function getIndividuos(establecimientoId: number, sexo?: Sexo): Promise<IndividuoResumen[]> {
  const response = await axiosClient.get<IndividuoResumen[]>(
    `/establecimientos/${establecimientoId}/genealogia/individuos`, { params: { sexo } });
  return response.data;
}

/** Madre y padre por individuoId; null es desconocido (y borra el que había). Productor y veterinario. */
export async function editarProgenitores(
  animalId: number, data: { madreId: number | null; padreId: number | null },
): Promise<AnimalResponse> {
  const response = await axiosClient.put<AnimalResponse>(`/animales/${animalId}/genealogia`, data);
  return response.data;
}

/** Un registro externo del pedigrí. Su id es un individuoId: va como madreId/padreId. */
export interface Externo {
  id: number;
  nombre: string;
  codigoNaab: string | null;
  registro: string | null;
  sexo: Sexo;
  raza: string | null;
  fechaNacimiento: string | null;
  disponibleServicio: boolean;
  madre: IndividuoResumen | null;
  padre: IndividuoResumen | null;
}

export interface ExternoRequest {
  nombre: string;
  codigoNaab: string | null;
  registro: string | null;
  sexo: Sexo;
  raza: string | null;
  fechaNacimiento: string | null;
  madreId: number | null;
  padreId: number | null;
  /** Solo machos: el campo tiene su semen. */
  disponibleServicio: boolean;
}

export async function getExternos(establecimientoId: number): Promise<Externo[]> {
  const response = await axiosClient.get<Externo[]>(`/establecimientos/${establecimientoId}/externos`);
  return response.data;
}

/** Alta y edición: productor y veterinario. Las reglas (NAAB único, progenitores) las valida el servidor. */
export async function crearExterno(establecimientoId: number, data: ExternoRequest): Promise<Externo> {
  const response = await axiosClient.post<Externo>(`/establecimientos/${establecimientoId}/externos`, data);
  return response.data;
}

export async function editarExterno(id: number, data: ExternoRequest): Promise<Externo> {
  const response = await axiosClient.put<Externo>(`/externos/${id}`, data);
  return response.data;
}

/** Un individuo del árbol; madre/padre null es desconocido (o más allá de la profundidad pedida). */
export interface NodoArbol {
  individuo: IndividuoResumen;
  madre: NodoArbol | null;
  padre: NodoArbol | null;
}

export interface ArbolGenealogico {
  generaciones: number;
  raiz: NodoArbol;
  /** Hijos directos, bajas incluidas. */
  descendencia: IndividuoResumen[];
  /** Generación 1 = padres (2 lugares), 2 = abuelos (4)... */
  completitud: { generacion: number; conocidos: number; posibles: number }[];
}

/** Ancestros hasta 1..6 generaciones. Productor, veterinario y campero. */
export async function getArbol(animalId: number, generaciones: number): Promise<ArbolGenealogico> {
  const response = await axiosClient.get<ArbolGenealogico>(`/animales/${animalId}/genealogia`, { params: { generaciones } });
  return response.data;
}

export type Veredicto = 'APTO' | 'PRECAUCION' | 'EVITAR';

/** Una vaca con un toro: el F de la cría (0..1), su veredicto y cuánto se conoce de cada pedigrí (de 126 lugares). */
export interface Apareamiento {
  toro: IndividuoResumen;
  coeficiente: number;
  veredicto: Veredicto;
  relacion: string;
  completitudVaca: { conocidos: number; posibles: number };
  completitudToro: { conocidos: number; posibles: number };
  /** Alguno de los dos no tiene ningún progenitor cargado: un 0 % no quiere decir "seguro". */
  pedigriIncompleto: boolean;
  /** Solo en el detalle de la pareja. */
  ancestrosComunes: { individuo: IndividuoResumen; generacionesVaca: number; generacionesToro: number }[] | null;
}

/** Los toros candidatos para la vaca, del menor F al mayor. */
export async function getApareamientos(vacaId: number): Promise<Apareamiento[]> {
  const response = await axiosClient.get<Apareamiento[]>(`/animales/${vacaId}/apareamientos`);
  return response.data;
}

/** La pareja con los ancestros comunes. */
export async function getApareamiento(vacaId: number, toroIndividuoId: number): Promise<Apareamiento> {
  const response = await axiosClient.get<Apareamiento>(`/animales/${vacaId}/apareamientos/${toroIndividuoId}`);
  return response.data;
}
