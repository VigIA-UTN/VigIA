import axiosClient from './axiosClient';
import type { AlertaResponse, VentanaInseminacionResponse } from './alertaApi';
import type { IntervencionResponse } from './animalesApi';

/** Lo que el Dashboard muestra de cada animal (la cola y las ventanas llevan a su ficha). */
export interface AnimalResumen {
  id: number;
  idCaravanaOficial: string | null;
  alias: string | null;
  rodeoLoteNombre: string | null;
}

/** Un celo con su ventana de inseminación. */
export interface VentanaAlerta {
  alerta: AlertaResponse;
  animal: AnimalResumen | null;
  ventana: VentanaInseminacionResponse;
}

/** Los umbrales con los que el backend calculó el Dashboard. */
export interface UmbralesDashboard {
  horasSinSenial: number;
  bateriaBajaPorcentaje: number;
  horasVentanaPorVencer: number;
  diasDiagnosticoInseminada: number;
  colaMax: number;
  horasSaludSinAtender: number;
  diasVaciaLarga: number;
  diasGestacion: number;
}

export type TipoTendencia = 'CELO' | 'SALUD' | 'FUERA_DE_PERIMETRO';

export interface TendenciaResponse {
  /** Semanas ISO (`2026-W45`), la actual al final. */
  semanas: string[];
  tipos: TipoTendencia[];
  datos: Record<TipoTendencia, number[]>;
}

/** Pestaña "Hoy" (H0043), calculada en el backend. */
export interface CentroMandoResponse {
  /** `celo` no incluye los anestros. */
  alertasPendientes: { total: number; celo: number; anestro: number; salud: number; perimetro: number; aislamiento: number; abigeato: number };
  ventanasAbiertas: { total: number; porVencer: number; perdidasUltimos30Dias: number };
  /** Los `ids` son los animales de cada indicador, para abrir su lista. */
  bajoObservacion: { total: number; enfermos: number; ids: number[] };
  cobertura: {
    total: number;
    ok: number;
    calibrando: number;
    sinSenial: number;
    bateriaBaja: number;
    sinCaravana: number;
    porcentaje: number;
    idsCalibrando: number[];
    idsSinSenial: number[];
    idsBateriaBaja: number[];
    idsSinCaravana: number[];
  };
  /** Lo más urgente, ya ordenado y recortado: alertas pendientes y celos confirmados sin inseminar (`estado` CONFIRMADA). */
  cola: { alerta: AlertaResponse; animal: AnimalResumen | null; ventana: VentanaInseminacionResponse | null }[];
  /** Abiertas primero, cada grupo por tiempo restante. */
  ventanas: VentanaAlerta[];
  /** Celos confirmados sin inseminación cargada, hasta que cierra su ventana. */
  porInseminar: VentanaAlerta[];
  embudo: {
    totalReproductivos: number;
    /** Por estado reproductivo, en el orden del embudo (`SIN_ESTADO` si no tiene). */
    distribucion: Record<string, number>;
    diasAbiertosPromedio: number;
    vacasAbiertas: number;
    inseminadasSinDiagnostico: number;
  };
  tendencia: TendenciaResponse;
  umbrales: UmbralesDashboard;
}

export async function getCentroMando(establecimientoId: number, rodeoId?: number): Promise<CentroMandoResponse> {
  const params = rodeoId ? { rodeoId } : undefined;
  const response = await axiosClient.get<CentroMandoResponse>(
    `/establecimientos/${establecimientoId}/dashboard/centro-mando`,
    { params },
  );
  return response.data;
}

/** Pestaña "Salud y reproducción" (H0044), calculada en el backend. */
export interface SaludReproduccionResponse {
  periodoDias: number;
  indicadores: {
    diasAbiertosPromedio: number;
    vacasAbiertas: number;
    idsVacasAbiertas: number[];
    saludSinAtender: number;
    celosSinAtender: number;
    celosPorVencer: number;
    animalesEnCalibracion: number;
    idsEnCalibracion: number[];
  };
  /** Abiertas primero, cada grupo por tiempo restante. */
  ventanas: VentanaAlerta[];
  embudo: {
    totalReproductivos: number;
    distribucion: Record<string, number>;
    vaciasLargas: AnimalResumen[];
    inseminadasSinDiagnostico: AnimalResumen[];
    anestroSinIntervencion: AnimalResumen[];
    completitudPorcentaje: number;
  };
  /** De la más vieja a la más nueva. */
  alertasSaludSinAtender: { alerta: AlertaResponse; animal: AnimalResumen | null }[];
  /** Enfermos primero. */
  enObservacion: {
    animal: AnimalResumen;
    estadoSalud: 'ENFERMO' | 'EN_OBSERVACION';
    ultimaIntervencionTipo: IntervencionResponse['tipo'] | null;
    diasSinIntervencion: number | null;
  }[];
  partos: {
    /** Las próximas 12 semanas, cada una de 7 días desde hoy (`desde` en `YYYY-MM-DD`). */
    semanas: { desde: string; animales: AnimalResumen[] }[];
    /** Desde el lunes de esta semana y por un año; solo los días con partos. */
    porDia: { fecha: string; animales: AnimalResumen[] }[];
    gestantesSinFecha: number;
    /** Con la fecha de parto esperada ya pasada. */
    vencidos: AnimalResumen[];
    totalGestantes: number;
  };
  desempenyo: {
    reproductivos: number;
    celosDetectados: number;
    /** Los confirmados. */
    celosAtendidos: number;
    celosDescartados: number;
    ventanasPerdidas: number;
    /** Sin repetir: pueden ser menos que las ventanas. */
    idsVentanasPerdidas: number[];
    inseminadas: number;
    gestantes: number;
    /** Siguen sin diagnóstico de preñez. */
    inseminadasSinDiagnostico: number;
  };
  reincidencia: {
    animales: { animal: AnimalResumen | null; alertas: number }[];
    /** `id` null: animales sin lote. */
    lotes: { id: number | null; nombre: string; salidas: number }[];
  };
  ultimaIntervencion: {
    masReciente: {
      animal: AnimalResumen | null;
      tipo: IntervencionResponse['tipo'];
      fechaHora: string;
      interventor: string | null;
    } | null;
    sinIntervencionHaceMas: { animal: AnimalResumen; dias: number | null }[];
  };
  umbrales: UmbralesDashboard;
}

export async function getSaludReproduccion(
  establecimientoId: number,
  periodoDias: number,
  rodeoId?: number,
): Promise<SaludReproduccionResponse> {
  const params = rodeoId ? { periodoDias, rodeoId } : { periodoDias };
  const response = await axiosClient.get<SaludReproduccionResponse>(
    `/establecimientos/${establecimientoId}/dashboard/salud-reproduccion`,
    { params },
  );
  return response.data;
}

/** Pestaña "Por lote y equipo" (H0045), de todo el establecimiento, calculada en el backend. */
export interface ResumenEjecutivoResponse {
  periodoDias: number;
  /** Una fila por rodeo activo. */
  rodeos: {
    id: number;
    nombre: string;
    animales: number;
    coberturaPorcentaje: number;
    alertasPendientes: number;
    alertasCada100: number;
    ventanasPerdidas: number;
    vaciasLargasPorcentaje: number;
  }[];
  /** Promedio de los rodeos con animales, para destacar los que se apartan. */
  promedio: {
    coberturaPorcentaje: number;
    alertasCada100: number;
    ventanasPerdidas: number;
    vaciasLargasPorcentaje: number;
  };
  tendencia: TendenciaResponse;
  equipo: {
    enCola: number;
    porcentajeAtendidas: number;
    porcentajeDescartadas: number;
    /** Alertas del período sobre las que se calculan las atendidas. */
    totalGeneradas: number;
    totalAtendidas: number;
    tiempoAtencion: { rango: string; alertas: number }[];
  };
  umbrales: UmbralesDashboard;
}

export async function getResumenEjecutivo(
  establecimientoId: number,
  periodoDias: number,
): Promise<ResumenEjecutivoResponse> {
  const response = await axiosClient.get<ResumenEjecutivoResponse>(
    `/establecimientos/${establecimientoId}/dashboard/resumen-ejecutivo`,
    { params: { periodoDias } },
  );
  return response.data;
}
