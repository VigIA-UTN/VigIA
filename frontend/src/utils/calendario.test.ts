import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  cuando, diasDeLaGrilla, hoyEnArgentina, nombreDelMes, sinContinuaciones, sumarDias, sumarMeses,
} from './calendario';

afterEach(() => { vi.useRealTimers(); vi.unstubAllEnvs(); });

describe('diasDeLaGrilla', () => {
  it.each([
    ['2026-12', 35, '2026-11-30', '2027-01-03'],
    ['2027-01', 35, '2026-12-28', '2027-01-31'],
    ['2028-02', 35, '2028-01-31', '2028-03-05'],
    // El mes puede ocupar justo 4 semanas, o 6.
    ['2027-02', 28, '2027-02-01', '2027-02-28'],
    ['2027-05', 42, '2027-04-26', '2027-06-06'],
  ])('%s: %i días, de lunes %s a domingo %s', (mes, cantidad, primero, ultimo) => {
    const dias = diasDeLaGrilla(mes);
    expect(dias).toHaveLength(cantidad);
    expect(dias[0]).toBe(primero);
    expect(dias.at(-1)).toBe(ultimo);
    expect(new Set(dias).size).toBe(cantidad);
  });

  it('febrero de 2028 tiene 29 días', () => {
    const dias = diasDeLaGrilla('2028-02');
    expect(dias.filter(d => d.startsWith('2028-02'))).toHaveLength(29);
    expect(dias).toContain('2028-02-29');
  });
});

describe('cuentas de fechas', () => {
  it('cruzan el año en los dos sentidos', () => {
    expect(sumarMeses('2026-12', 1)).toBe('2027-01');
    expect(sumarMeses('2027-01', -1)).toBe('2026-12');
    expect(sumarDias('2026-12-29', 365)).toBe('2027-12-29');
  });

  it('escribe el mes y el día sin correrlos', () => {
    expect(nombreDelMes('2027-01')).toBe('Enero 2027');
    expect(cuando({ fecha: '2026-12-29', hora: '17:00' })).toBe('Mar 29/12 · 17:00');
    expect(cuando({ fecha: '2027-01-03', hora: null })).toBe('Dom 3/1 · Todo el día');
  });
});

describe('sinContinuaciones', () => {
  it('deja el primer día de los de varios días, y no toca los que tienen hora ni los que no son seguidos', () => {
    const viaje = { titulo: 'Viaje', fecha: '2026-12-30', hora: '10:00' };
    const feria = { titulo: 'Feria', fecha: '2026-12-31', hora: null };
    const gimnasio = ['2026-12-30', '2026-12-31'].map(fecha => ({ titulo: 'Gimnasio', fecha, hora: '19:00' }));
    const otraFeria = { ...feria, fecha: '2027-01-03' };
    expect(sinContinuaciones([
      viaje, ...gimnasio, { ...viaje, fecha: '2026-12-31', hora: null }, feria,
      { ...viaje, fecha: '2027-01-01', hora: null }, { ...feria, fecha: '2027-01-01' }, otraFeria,
    ])).toEqual([viaje, ...gimnasio, feria, otraFeria]);
  });
});

describe('hoyEnArgentina', () => {
  it.each([
    ['2027-01-01T02:59:00Z', '2026-12-31'], // 23:59 en Argentina, ya 1° de enero en UTC
    ['2027-01-01T03:00:00Z', '2027-01-01'],
  ])('%s es %s, con el navegador en UTC', (instante, fecha) => {
    vi.stubEnv('TZ', 'UTC');
    vi.useFakeTimers({ now: new Date(instante) });
    expect(hoyEnArgentina()).toBe(fecha);
  });
});
