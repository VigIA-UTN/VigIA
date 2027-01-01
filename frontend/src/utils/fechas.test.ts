import { describe, it, expect } from 'vitest';
import { formatDateTime, formatDiaMes, formatFecha, formatFechaLocal, lunesDeSemanaIso } from './fechas';

describe('fechas', () => {
  it('formatFecha acepta ISO y timestamp', () => {
    expect(formatFecha('2026-03-05T10:00:00')).toBe('05/03/2026');
    expect(formatFecha(new Date(2026, 2, 5).getTime())).toBe('05/03/2026');
  });

  it('formatFechaLocal no corre el día de una fecha sin hora', () => {
    expect(formatFechaLocal('2026-03-05')).toBe('05/03/2026');
  });

  it('formatDiaMes escribe el día y la fecha con barra', () => {
    expect(formatDiaMes(new Date(2027, 0, 2))).toBe('sáb 02/01');
  });

  it('muestra una raya si no hay fecha o es inválida', () => {
    for (const f of [formatFecha, formatDateTime]) {
      expect(f(null)).toBe('—');
      expect(f('no es fecha')).toBe('—');
    }
  });

  it('lunesDeSemanaIso: también en el cambio de año', () => {
    expect(lunesDeSemanaIso('2026-W45')).toBe('02/11');
    expect(lunesDeSemanaIso('2026-W01')).toBe('29/12');
    expect(lunesDeSemanaIso('2026-W53')).toBe('28/12');
    expect(lunesDeSemanaIso('2027-W01')).toBe('04/01');
  });
});
