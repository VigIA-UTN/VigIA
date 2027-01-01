import {
  BarChart, Bar, XAxis, YAxis, CartesianGrid, Tooltip, Legend, ErrorBar, ResponsiveContainer,
} from 'recharts';
import type { BloqueComparativo, DetalleSanitario } from '../api/alertaApi';
import SeveridadBadge from './ui/SeveridadBadge';
import { formatDateTime } from '../utils/fechas';

// ─── Gráfico comparativo ─────────────────────────────────────────────────────

interface ChartRow {
  bloque: string;
  actual: number | null;
  referencia: number | null;
  desvio: number | null;
}

function toRows(serie: BloqueComparativo[]): ChartRow[] {
  return serie.map((b) => ({
    bloque: b.bloque,
    actual: b.actual,
    referencia: b.referenciaMedia,
    desvio: b.referenciaDesvio,
  }));
}

interface TooltipProps {
  active?: boolean;
  label?: string;
  payload?: { name: string; value: number | null; color: string; payload: ChartRow }[];
}

function ChartTooltip({ active, label, payload }: TooltipProps) {
  if (!active || !payload?.length) return null;
  const row = payload[0]?.payload;
  return (
    <div style={{ background: '#fff', border: '1px solid #E2E8F0', borderRadius: 8, padding: '8px 12px', fontSize: '0.82rem', boxShadow: '0 2px 8px rgba(0,0,0,0.08)' }}>
      <p style={{ margin: 0, fontWeight: 700, color: '#1E3A5F' }}>{label}</p>
      <p style={{ margin: '4px 0 0', color: '#1A3558' }}>
        Actual: {row?.actual != null ? row.actual.toFixed(1) : 'sin datos'}
      </p>
      <p style={{ margin: '2px 0 0', color: '#475569' }}>
        Lo habitual: {row?.referencia != null ? row.referencia.toFixed(1) : 'sin datos'}
        {row?.desvio != null ? ` ± ${row.desvio.toFixed(1)}` : ''}
      </p>
    </div>
  );
}

function ComparativoChart({ titulo, serie }: { titulo: string; serie: BloqueComparativo[] | null }) {
  const sinTelemetria = serie == null;
  const rows = serie ? toRows(serie) : [];
  const hayReferencia = rows.some((r) => r.referencia != null);
  const hayActual = rows.some((r) => r.actual != null);

  return (
    <div className="card border-0 shadow-sm rounded-4 mb-3">
      <div className="card-body">
        <h4 className="fw-semibold mb-2" style={{ color: '#1E3A5F', fontSize: '1rem' }}>{titulo}</h4>

        {sinTelemetria || !hayActual ? (
          <div className="text-muted text-center py-4" style={{ fontSize: '0.85rem' }}>
            <i className="bi bi-graph-up d-block fs-4 mb-2" />
            No llegaron datos suficientes de la caravana para armar el gráfico.
          </div>
        ) : (
          <>
            <table className="visually-hidden">
              <caption>{titulo}</caption>
              <thead><tr><th>Horas</th><th>Actual</th><th>Lo habitual</th></tr></thead>
              <tbody>
                {rows.map((r) => (
                  <tr key={r.bloque}>
                    <th>{r.bloque}</th><td>{r.actual?.toFixed(1) ?? 'sin datos'}</td><td>{r.referencia?.toFixed(1) ?? 'sin datos'}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            <div aria-hidden>
            <ResponsiveContainer width="100%" height={190}>
              <BarChart accessibilityLayer={false} data={rows} margin={{ top: 8, right: 8, left: -18, bottom: 0 }} barGap={2} barCategoryGap="28%">
                <CartesianGrid strokeDasharray="3 3" stroke="#F0F4F8" vertical={false} />
                <XAxis dataKey="bloque" tick={{ fontSize: 12, fill: '#475569' }} axisLine={false} tickLine={false} />
                <YAxis tick={{ fontSize: 12, fill: '#475569' }} axisLine={false} tickLine={false} />
                <Tooltip content={<ChartTooltip />} cursor={{ fill: 'rgba(0,0,0,0.03)' }} />
                <Legend wrapperStyle={{ fontSize: '0.875rem' }} formatter={(nombre) => <span style={{ color: '#334155' }}>{nombre}</span>} />
                <Bar dataKey="actual" name="Actual" fill="#1A3558" radius={[4, 4, 0, 0]} maxBarSize={26} />
                {hayReferencia && (
                  <Bar dataKey="referencia" name="Lo habitual" fill="#8292A8" radius={[4, 4, 0, 0]} maxBarSize={26}>
                    <ErrorBar dataKey="desvio" width={4} strokeWidth={1.5} stroke="#334155" />
                  </Bar>
                )}
              </BarChart>
            </ResponsiveContainer>
            </div>
            {!hayReferencia && (
              <p className="text-muted mb-0 mt-1" style={{ fontSize: '0.875rem' }}>
                <i className="bi bi-info-circle me-1" />
                Todavía no sabemos cómo se mueve normalmente este animal: se muestra solo lo actual.
              </p>
            )}
          </>
        )}
      </div>
    </div>
  );
}

// ─── Componente principal ────────────────────────────────────────────────────

export default function SanitarioAlertDetail({ detalle }: { detalle: DetalleSanitario }) {
  return (
    <>
      {/* Descripción del desvío + severidad */}
      <div>
        <h3 className="h6 fw-bold mb-3 d-flex align-items-center gap-2" style={{ color: '#1E3A5F' }}>
          Desvío sanitario detectado
        </h3>
        <div className="card border-0 shadow-sm rounded-4">
          <div className="card-body">
            <div className="d-flex justify-content-between align-items-center">
              <span className="text-muted" style={{ fontSize: '0.85rem' }}>Severidad</span>
              <SeveridadBadge severidad={detalle.severidad} />
            </div>
          </div>
        </div>
      </div>

      {/* Posible causa */}
      <div className="p-3 rounded-3 d-flex gap-3 align-items-start" style={{ backgroundColor: '#FFF5F5', color: '#742A2A', border: '1px solid #FEB2B2' }}>
        <i className="bi bi-clipboard2-pulse fs-5 mt-1" style={{ color: '#E53E3E' }} />
        <div>
          <span className="fw-semibold d-block mb-1">Posible causa</span>
          <p className="m-0" style={{ fontSize: '0.95rem' }}>
            {detalle.posibleCausa || 'Todavía no sabemos la causa.'}
          </p>
        </div>
      </div>

      {/* Gráfico comparativo actual vs. referencia */}
      <div>
        <h3 className="h6 fw-bold mb-3 d-flex align-items-center gap-2" style={{ color: '#1E3A5F' }}>
          Cómo se movió, comparado con lo habitual
        </h3>
        <ComparativoChart
          titulo="Cuánto se movió cada 6 horas"
          serie={detalle.serieActividad}
        />
        <ComparativoChart
          titulo="Cuánto caminó cada 6 horas"
          serie={detalle.serieDesplazamiento}
        />
        <p className="m-0" style={{ color: '#475569', fontSize: '0.875rem' }}>
          Los números son un índice para comparar al animal con él mismo: no son pasos ni kilómetros.
        </p>
      </div>

      {/* Metadatos del análisis */}
      <div>
        <h3 className="h6 fw-bold mb-3 d-flex align-items-center gap-2" style={{ color: '#1E3A5F' }}>
          Período analizado
        </h3>
        <div className="card border-0 shadow-sm rounded-4">
          <div className="card-body d-flex flex-wrap gap-3">
            <div style={{ flex: '1 1 12rem', minWidth: 0 }}>
              <small className="text-muted d-block mb-1">Datos usados</small>
              <span className="fw-semibold text-dark text-break">
                {formatDateTime(detalle.ventanaDesde)} → {formatDateTime(detalle.ventanaHasta)}
              </span>
            </div>
            <div style={{ flex: '1 1 12rem', minWidth: 0 }}>
              <small className="text-muted d-block mb-1">Lo habitual</small>
              <span className="fw-semibold text-dark text-break">
                {detalle.perfilCalculadoEn ? `calculado ${formatDateTime(detalle.perfilCalculadoEn)}` : 'no disponible'}
              </span>
            </div>
          </div>
        </div>
      </div>
    </>
  );
}
