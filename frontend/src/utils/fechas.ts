/** 'YYYY-MM-DD' (o 'YYYY-MM') -> 'DD/MM/YYYY' (o 'MM/YYYY'); '—' si no hay valor. */
export function formatFechaLocal(iso: string | null | undefined) {
    if (!iso) return '—';
    const [y, m, d] = iso.split('-');
    if (d) return `${d.substring(0, 2)}/${m}/${y}`;
    return `${m}/${y}`;
}

/** Fecha local de hoy como 'YYYY-MM-DD' (sirve para el `max` de inputs date). */
export function hoyIso() {
    const d = new Date();
    return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

/** Fecha y hora locales de ahora como 'YYYY-MM-DDTHH:MM' (sirve para el `max` de inputs datetime-local). */
export const ahoraLocal = () => new Date(Date.now() - new Date().getTimezoneOffset() * 60000).toISOString().slice(0, 16);

/** Instante (ISO con hora o timestamp) -> 'DD/MM/YYYY'. Para una fecha sin hora va formatFechaLocal, que no corre el día. */
export function formatFecha(t: string | number | null | undefined) {
    if (t === null || t === undefined || t === '') return '—';
    const d = new Date(t);
    if (isNaN(d.getTime())) return '—';
    return d.toLocaleDateString('es-AR', { day: '2-digit', month: '2-digit', year: 'numeric' });
}

/** Instante -> 'DD/MM/YYYY' con la hora. */
export function formatDateTime(dt: string | null | undefined) {
    if (!dt) return '—';
    const d = new Date(dt);
    if (isNaN(d.getTime())) return '—';
    return d.toLocaleString('es-AR', { day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit' });
}

/** Timestamp -> 'HH:MM'. */
export function formatHora(t: number) {
    return new Date(t).toLocaleTimeString('es-AR', { hour: '2-digit', minute: '2-digit', hour12: false });
}

/** Fecha -> 'sáb 02/01'. */
export function formatDiaMes(d: Date) {
    const dia = d.toLocaleDateString('es-AR', { weekday: 'short' });
    return `${dia} ${String(d.getDate()).padStart(2, '0')}/${String(d.getMonth() + 1).padStart(2, '0')}`;
}

/** Minutos -> '50 min', '2 h 15 min' o '3 d 4 h'. */
export function formatMinutos(min: number) {
    const m = Math.floor(min);
    const h = Math.floor(m / 60);
    if (h < 1) return `${m} min`;
    const [mayor, menor] = h < 24
        ? [`${h} h`, m % 60 && `${m % 60} min`]
        : [`${Math.floor(h / 24)} d`, h % 24 && `${h % 24} h`];
    return menor ? `${mayor} ${menor}` : mayor;
}

/** Semana ISO ('2026-W45') -> su lunes como 'DD/MM'. */
export function lunesDeSemanaIso(semana: string) {
    const [anio, n] = semana.split('-W').map(Number);
    // El 4 de enero siempre está en la semana 1. En UTC, para que ningún cambio de hora corra el día.
    const d = new Date(Date.UTC(anio, 0, 4));
    d.setUTCDate(4 - ((d.getUTCDay() + 6) % 7) + (n - 1) * 7);
    return `${String(d.getUTCDate()).padStart(2, '0')}/${String(d.getUTCMonth() + 1).padStart(2, '0')}`;
}
