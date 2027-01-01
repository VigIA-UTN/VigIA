import { useEffect, useId, useState } from 'react';
import { Button } from 'react-bootstrap';
import type { DiagnosticoResponse } from '../api/diagnosticoApi';
import { crearDiagnostico, getDiagnosticos, mensajeErrorDiagnostico } from '../api/diagnosticoApi';
import { formatDateTime } from '../utils/fechas';

interface DiagnosticoSectionProps {
  alertaId: number;
  animalId: number;
  /** Mostrar el formulario de carga (solo rol VETERINARIO). Los diagnósticos de la alerta siempre se muestran. */
  showForm: boolean;
  /** El formulario recién apareció por lo que hizo el usuario: recibe el foco. */
  enfocar?: boolean;
  onRegistrado?: () => void;
}

export default function DiagnosticoSection({ alertaId, animalId, showForm, enfocar, onRegistrado }: DiagnosticoSectionProps) {
  const idError = useId();
  const [diag, setDiag] = useState('');
  const [trat, setTrat] = useState('');
  const [error, setError] = useState(false);
  const [enviando, setEnviando] = useState(false);
  const [errorEnvio, setErrorEnvio] = useState<string | null>(null);

  const [historial, setHistorial] = useState<DiagnosticoResponse[]>([]);
  const [loadingHistorial, setLoadingHistorial] = useState(true);
  const [errorHistorial, setErrorHistorial] = useState(false);
  const [intento, setIntento] = useState(0);

  useEffect(() => {
    let isMounted = true;
    const fetchHistorial = async () => {
      setLoadingHistorial(true);
      setErrorHistorial(false);
      try {
        const data = await getDiagnosticos({ animalId });
        if (isMounted) setHistorial(data.filter((d) => d.alertaId === alertaId));
      } catch (err) {
        console.error('Error cargando historial clínico:', err);
        if (isMounted) setErrorHistorial(true);
      } finally {
        if (isMounted) setLoadingHistorial(false);
      }
    };
    fetchHistorial();
    return () => {
      isMounted = false;
    };
  }, [animalId, alertaId, intento]);

  const handleSubmit = async () => {
    if (!diag.trim()) {
      setError(true);
      return;
    }
    setEnviando(true);
    setErrorEnvio(null);
    try {
      const nuevo = await crearDiagnostico(alertaId, { diagnostico: diag.trim(), tratamiento: trat.trim() });
      setHistorial((h) => [nuevo, ...h]);
      setDiag('');
      setTrat('');
      setError(false);
      onRegistrado?.();
    } catch (err) {
      setErrorEnvio(mensajeErrorDiagnostico(err));
    } finally {
      setEnviando(false);
    }
  };

  return (
    <>
      {showForm && (
        <div>
          <h3 className="h6 fw-bold mb-3 d-flex align-items-center gap-2" style={{ color: '#1E3A5F' }}>
            Cargar diagnóstico
          </h3>
          <div className="card border-0 shadow-sm rounded-4">
            <div className="card-body d-flex flex-column gap-3">
              <label className="d-flex flex-column gap-2">
                <span style={{ fontSize: '0.85rem', color: '#5A6670' }}>Diagnóstico</span>
                <textarea
                  className="form-control rounded-3"
                  autoFocus={enfocar}
                  aria-invalid={error}
                  aria-describedby={error ? idError : undefined}
                  rows={2}
                  maxLength={200}
                  value={diag}
                  onChange={(e) => { setDiag(e.target.value); setError(false); }}
                  style={{ resize: 'none', borderColor: error ? '#D50000' : undefined, borderWidth: error ? 2 : undefined }}
                />
                {error && <span id={idError} role="alert" style={{ color: '#D50000', fontSize: '0.85rem' }}>Ingresá el diagnóstico.</span>}
              </label>
              <label className="d-flex flex-column gap-2">
                <span className="d-flex justify-content-between" style={{ fontSize: '0.85rem', color: '#5A6670' }}>
                  <span>Indicación o tratamiento</span>
                  <span>{trat.length}/500</span>
                </span>
                <textarea
                  className="form-control rounded-3"
                  rows={3}
                  maxLength={500}
                  value={trat}
                  onChange={(e) => setTrat(e.target.value)}
                  style={{ resize: 'none' }}
                />
              </label>
              <Button variant="vigia" className="py-2" onClick={handleSubmit} disabled={enviando}>
                {enviando ? 'Registrando...' : 'Registrar diagnóstico'}
              </Button>
              {errorEnvio && <span role="alert" style={{ color: '#D50000', fontSize: '0.85rem' }}>{errorEnvio}</span>}
            </div>
          </div>
        </div>
      )}

      <div>
        <div className="d-flex justify-content-between align-items-baseline mb-3">
          <h3 className="h6 fw-bold m-0 d-flex align-items-center gap-2" style={{ color: '#1E3A5F' }}>
            Diagnósticos de esta alerta
          </h3>
        </div>
        {loadingHistorial ? (
          <div className="d-flex align-items-center gap-2 text-muted">
            <div className="spinner-border spinner-border-sm" role="status"><span className="visually-hidden">Cargando...</span></div>
            <small>Cargando historial clínico...</small>
          </div>
        ) : errorHistorial ? (
          <div className="card border-0 shadow-sm rounded-4">
            <div className="card-body d-flex align-items-center justify-content-between gap-3" role="alert">
              <p className="m-0" style={{ fontSize: '0.95rem', color: '#B00000' }}>
                No se pudo cargar el historial clínico.
              </p>
              <Button variant="vigia-outline" size="sm" className="panel-lateral-btn" onClick={() => setIntento((n) => n + 1)}>Reintentar</Button>
            </div>
          </div>
        ) : historial.length === 0 ? (
          <div className="card border-0 shadow-sm rounded-4">
            <div className="card-body">
              <p className="m-0" style={{ fontSize: '0.95rem', color: '#5A6670' }}>
                Todavía no hay diagnósticos para esta alerta.
              </p>
            </div>
          </div>
        ) : (
          <div className="d-flex flex-column gap-2">
            {historial.map((h) => (
              <div key={h.id} className="card border-0 shadow-sm rounded-4">
                <div className="card-body d-flex flex-column gap-1">
                  <small style={{ color: '#5A6670' }}>{formatDateTime(h.fechaRegistro)} · {h.veterinarioNombre}</small>
                  <span style={{ fontSize: '1.05rem', fontWeight: 500, color: '#1E3A5F' }}>{h.diagnostico}</span>
                  <p className="m-0" style={{ fontSize: '0.95rem', color: '#263238' }}>{h.tratamiento || '—'}</p>
                </div>
              </div>
            ))}
          </div>
        )}
      </div>
    </>
  );
}
