import type { AlertaResponse, VentanaInseminacionResponse } from '../api/alertaApi';
import { esAnestro, tieneDatoDesactualizado } from '../api/alertaApi';
import type { UmbralesDashboard } from '../api/dashboardApi';
import { formatMinutos } from './fechas';

export const AVISO_CAMPERO_SALUD = 'Avisar al productor o al veterinario: son quienes procesan esta alerta.';

export type NivelTiempo = 'urgente' | 'warning' | 'ok' | 'futura';

export interface FilaCola {
    /** Lo que dice el chip. */
    tipo: string;
    /** Solo lo que no dicen el tipo, el tiempo ni el botón; la acción recomendada está en el detalle. */
    aviso: string | null;
    tiempo: string;
    nivel: NivelTiempo;
    /** Botón destacado: ventana abierta por vencer, salida de perímetro o posible robo. */
    destacar: boolean;
    /** 'Cargar': el celo ya se confirmó y falta la inseminación. */
    boton: 'Atender' | 'Ver' | 'Cargar';
}

/** Horas desde un instante hasta `ahora` (ms); nunca negativas. */
export const horasDesde = (ts: string, ahora: number) => Math.max(0, (ahora - new Date(ts).getTime()) / 3600e3);

/** Los segundos que manda el backend valen para cuando respondió (`recibidoEn`): los corre hasta `ahora`. */
export const segundosRestantes = (v: VentanaInseminacionResponse, recibidoEn: number, ahora: number) =>
    Math.max(0, v.tiempoRestanteSegundos - Math.max(0, ahora - recibidoEn) / 1000);

/** Texto y color de una ventana. En una FUTURA los segundos son los que faltan para que abra. */
export function tiempoVentana(estado: VentanaInseminacionResponse['estado'], seg: number, horasPorVencer: number):
    { tiempo: string; nivel: NivelTiempo } {
    if (estado === 'FUTURA') return { tiempo: `Abre en ${formatMinutos(seg / 60)}`, nivel: 'futura' };
    if (estado === 'VENCIDA' || seg <= 0) return { tiempo: 'Ventana vencida', nivel: 'futura' };
    return { tiempo: `${formatMinutos(seg / 60)} restantes`, nivel: seg <= horasPorVencer * 3600 ? 'urgente' : 'ok' };
}

function etiquetaTipo(alerta: AlertaResponse): string {
    if (esAnestro(alerta)) return 'ANESTRO';
    switch (alerta.tipo) {
        case 'FUERA_DE_PERIMETRO': return 'PERÍMETRO';
        case 'AISLAMIENTO_SOCIAL': return 'AISLAMIENTO';
        case 'ABIGEATO': return 'POSIBLE ROBO';
        default: return alerta.tipo.replaceAll('_', ' ');
    }
}

/** Qué mostrar en cada fila de la "Cola de atención". El orden de la cola lo decide el backend. */
export function describirFila(
    { alerta, ventana }: { alerta: AlertaResponse; ventana: VentanaInseminacionResponse | null },
    umbrales: Pick<UmbralesDashboard, 'horasVentanaPorVencer' | 'horasSaludSinAtender'>,
    recibidoEn: number,
    ahora: number,
    rol: string | null,
): FilaCola {
    const tipo = etiquetaTipo(alerta);
    const sinSenial = tieneDatoDesactualizado(alerta) ? 'Sin señal: verificá en campo' : null;

    if (ventana && !esAnestro(alerta)) {
        const porInseminar = alerta.estado === 'CONFIRMADA';
        const t = tiempoVentana(ventana.estado, segundosRestantes(ventana, recibidoEn, ahora), umbrales.horasVentanaPorVencer);
        return {
            tipo, ...t, boton: porInseminar ? 'Cargar' : 'Atender',
            aviso: [porInseminar && 'Falta inseminar', sinSenial].filter(Boolean).join(' · ') || null,
            destacar: t.nivel === 'urgente',
        };
    }

    const horas = horasDesde(alerta.tsGeneracion, ahora);
    const tiempo = `Hace ${formatMinutos(horas * 60)}`;
    const base = { tipo, tiempo, aviso: sinSenial, nivel: 'ok' as NivelTiempo, destacar: false };

    if (alerta.tipo === 'FUERA_DE_PERIMETRO' || alerta.tipo === 'ABIGEATO') {
        return { ...base, nivel: 'urgente', destacar: true, boton: 'Atender' };
    }
    if (alerta.tipo === 'SALUD') {
        const nivel = horas > umbrales.horasSaludSinAtender ? 'warning' : 'ok';
        // El backend no deja que el campero procese alertas sanitarias.
        return rol === 'CAMPERO'
            ? { ...base, nivel, boton: 'Ver', aviso: 'La procesa el productor o el veterinario' }
            : { ...base, nivel, boton: 'Atender' };
    }
    return { ...base, boton: 'Atender' };
}
