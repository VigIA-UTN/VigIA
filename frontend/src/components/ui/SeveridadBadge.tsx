import type { SeveridadNivel } from '../../api/alertaApi';
import { SEVERIDAD } from '../../utils/severidadColores';

interface Props {
  severidad?: SeveridadNivel | null;
  size?: 'sm' | 'md';
  /** Con fondo, para tablas. Sin esto: texto y punto de color. */
  pill?: boolean;
}

export default function SeveridadBadge({ severidad, size = 'md', pill }: Props) {
  const fontSize = size === 'sm' ? '0.78rem' : '0.9rem';
  const colores = severidad && SEVERIDAD[severidad];
  if (!colores) return <span style={{ color: '#4A5568', fontWeight: 700, fontSize }}>{severidad || 'SIN DATO'}</span>;

  const { bar, bg, fg } = colores;
  if (pill) {
    return <span className="severidad-pill" style={{ background: bg, color: fg }}>{severidad}</span>;
  }
  const punto = size === 'sm' ? 8 : 10;
  return (
    <span className="d-inline-flex align-items-center gap-2" style={{ color: fg, fontWeight: 700, fontSize }}>
      {severidad}
      <span style={{ width: punto, height: punto, borderRadius: '50%', background: bar }} />
    </span>
  );
}
