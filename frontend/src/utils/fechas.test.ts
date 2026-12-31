import { describe, it, expect } from 'vitest';
import { formatDateTime, formatFecha, formatFechaLocal } from './fechas';

describe('fechas', () => {
  it('formatFecha acepta ISO y timestamp', () => {
    expect(formatFecha('2026-03-05T10:00:00')).toBe('05/03/2026');
    expect(formatFecha(new Date(2026, 2, 5).getTime())).toBe('05/03/2026');
  });

  it('formatFechaLocal no corre el día de una fecha sin hora', () => {
    expect(formatFechaLocal('2026-03-05')).toBe('05/03/2026');
  });

  it('muestra una raya si no hay fecha o es inválida', () => {
    for (const f of [formatFecha, formatDateTime]) {
      expect(f(null)).toBe('—');
      expect(f('no es fecha')).toBe('—');
    }
  });
});
