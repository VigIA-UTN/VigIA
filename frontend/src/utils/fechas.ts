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

/** Minutos -> '2 h 15 m' o '50 min'. */
export function formatMinutos(min: number) {
    return min >= 60 ? `${Math.floor(min / 60)} h ${String(min % 60).padStart(2, '0')} m` : `${min} min`;
}
