import type { Evento } from '../api/eventosApi';
import type { EventoPersonal } from '../api/googleCalendarApi';

/**
 * Fechas del calendario: 'YYYY-MM-DD' y meses 'YYYY-MM', siempre como texto. Las cuentas se hacen en UTC de punta a
 * punta, así ni la zona del navegador ni un cambio de hora corren el día.
 */

export const DIAS = ['Lun', 'Mar', 'Mié', 'Jue', 'Vie', 'Sáb', 'Dom'];
const MESES = ['enero', 'febrero', 'marzo', 'abril', 'mayo', 'junio',
  'julio', 'agosto', 'septiembre', 'octubre', 'noviembre', 'diciembre'];

const utc = (anio: number, mes: number, dia: number) => new Date(Date.UTC(anio, mes - 1, dia));
const partes = (fecha: string) => fecha.split('-').map(Number);
const aFecha = (d: Date) => d.toISOString().slice(0, 10);
/** 0 = lunes. */
const diaSemana = (d: Date) => (d.getUTCDay() + 6) % 7;

/** La fecha de hoy en el campo, no la del navegador ('sv-SE' escribe YYYY-MM-DD). */
export function hoyEnArgentina(): string {
  return new Date().toLocaleDateString('sv-SE', { timeZone: 'America/Argentina/Buenos_Aires' });
}

export function sumarDias(fecha: string, n: number): string {
  const [anio, mes, dia] = partes(fecha);
  return aFecha(utc(anio, mes, dia + n));
}

export function sumarMeses(mes: string, n: number): string {
  const [anio, m] = partes(mes);
  return aFecha(utc(anio, m + n, 1)).slice(0, 7);
}

/**
 * Los personales de varios días vienen una vez por día: deja solo el primero. Del segundo en adelante no tienen hora.
 * ponytail: se reconocen por el título, así que uno de todo el día que se repite a diario también queda una sola vez.
 * Para distinguirlos, la API tendría que mandar el id del evento.
 */
export function sinContinuaciones(personales: EventoPersonal[]): EventoPersonal[] {
  const clave = (fecha: string, titulo: string) => `${fecha}|${titulo}`;
  const todos = new Set(personales.map(p => clave(p.fecha, p.titulo)));
  return personales.filter(p => p.hora || !todos.has(clave(sumarDias(p.fecha, -1), p.titulo)));
}

/** Los días de las semanas completas (lunes a domingo) que cubren el mes. */
export function diasDeLaGrilla(mes: string): string[] {
  const [anio, m] = partes(mes);
  const previos = diaSemana(utc(anio, m, 1));
  const delMes = utc(anio, m + 1, 0).getUTCDate();
  return Array.from({ length: Math.ceil((previos + delMes) / 7) * 7 }, (_, i) => aFecha(utc(anio, m, 1 - previos + i)));
}

/** '2026-12' -> 'Diciembre 2026'. */
export function nombreDelMes(mes: string): string {
  const [anio, m] = partes(mes);
  return `${MESES[m - 1][0].toUpperCase()}${MESES[m - 1].slice(1)} ${anio}`;
}

/** '2026-12-29' -> '29 de diciembre'. */
export function diaYMes(fecha: string): string {
  const [, mes, dia] = partes(fecha);
  return `${dia} de ${MESES[mes - 1]}`;
}

/** 'Mar 29/12 · 17:00', o 'Mar 29/12 · Todo el día' si no tiene hora. */
export function cuando({ fecha, hora }: Pick<Evento, 'fecha' | 'hora'>): string {
  const [anio, mes, dia] = partes(fecha);
  return `${DIAS[diaSemana(utc(anio, mes, dia))]} ${dia}/${mes} · ${hora ?? 'Todo el día'}`;
}
