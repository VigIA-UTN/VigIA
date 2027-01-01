import { useId, useRef, useState } from 'react';
import { Button } from 'react-bootstrap';
import { intervenirAlerta, identificadorAnimal } from '../api/alertaApi';
import type { AlertaResponse, TipoIntervencion, TipoEstadoSaludResultante } from '../api/alertaApi';
import { mensajeDeError } from '../utils/errores';
import { ahoraLocal } from '../utils/fechas';
import { preguntarSiHayTexto, usePanelLateral } from '../hooks/usePanelLateral';
import { showAviso, type AccionAviso } from '../store/dialogStore';

const TIPO_LABELS: Record<TipoIntervencion, string> = {
  TRATAMIENTO: 'Tratamiento',
  VACUNACION: 'Vacunación',
  REVISION_VETERINARIA: 'Revisión veterinaria',
  INSEMINACION: 'Inseminación',
  OTRO: 'Otro',
};

const ESTADO_SALUD_LABELS: Record<TipoEstadoSaludResultante, string> = {
  SANO: 'Sano',
  EN_OBSERVACION: 'En observación',
  ENFERMO: 'Enfermo',
};

interface IntervencionFormPanelProps {
  alerta: AlertaResponse;
  /** Nombre o alias del animal para mostrar en el header */
  animalName?: string;
  onClose: () => void;
  onSuccess: (alertaActualizada: AlertaResponse) => void;
  /** Se ofrece después de guardar, para seguir con otra alerta. */
  siguiente?: AccionAviso;
  /** 'absolute' posiciona relativo al ancestro; 'fixed' relativo al viewport */
  mode?: 'absolute' | 'fixed';
}

export default function IntervencionFormPanel({
  alerta,
  animalName,
  onClose,
  onSuccess,
  siguiente,
  mode = 'absolute',
}: IntervencionFormPanelProps) {
  const isReproductive = (alerta.tipo || '').toUpperCase().includes('CELO');
  
  const id = useId();
  const panelRef = useRef<HTMLDivElement>(null);
  const [isClosing, setIsClosing] = useState(false);
  const [descripcion, setDescripcion] = useState('');
  const [toro, setToro] = useState('');
  const [fechaHora, setFechaHora] = useState('');
  const [tipo, setTipo] = useState<TipoIntervencion | ''>(isReproductive ? 'INSEMINACION' : '');
  const [estadoSalud, setEstadoSalud] = useState<TipoEstadoSaludResultante | ''>('');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const displayName = animalName ?? alerta.animalAlias ?? `#${identificadorAnimal(alerta)}`;

  const titulo = isReproductive ? 'Registrar inseminación' : 'Registrar intervención';

  // En una inseminación el tipo ya dice qué se hizo: la descripción es opcional.
  const esInseminacion = tipo === 'INSEMINACION';
  const incompleto = !tipo || (!esInseminacion && !descripcion.trim());
  // ponytail: el toro va en la descripción; una columna propia cuando haga falta filtrar o cruzar por toro.
  const texto = [esInseminacion && toro.trim() && `Toro: ${toro.trim()}`, descripcion.trim()].filter(Boolean).join('. ');

  const handleClose = () => {
    setIsClosing(true);
    setTimeout(() => onClose(), 280);
  };

  const cancelar = async () => {
    if (!loading && await preguntarSiHayTexto(panelRef.current)) handleClose();
  };

  const alTeclear = usePanelLateral(panelRef, cancelar, isClosing);

  const handleSubmit = async () => {
    // El `max` del campo solo limita el calendario: escrita a mano puede ser futura.
    if (fechaHora > ahoraLocal()) {
      setError('La fecha no puede ser futura.');
      return;
    }
    setLoading(true);
    setError(null);
    try {
      const resultado = await intervenirAlerta(alerta.id, {
        descripcion: texto || undefined,
        fechaHora: fechaHora || undefined,
        tipo: tipo || undefined,
        estadoSalud: tipo === 'REVISION_VETERINARIA' && estadoSalud ? estadoSalud : undefined,
      });
      showAviso(`${tipo === 'INSEMINACION' ? 'Inseminación' : 'Intervención'} registrada: ${displayName}`, siguiente);
      onSuccess(resultado);
      handleClose();
    } catch (err) {
      setError(mensajeDeError(err, 'Ocurrió un error al registrar la intervención.'));
      setLoading(false);
    }
  };

  return (
    <>
    {mode === 'fixed' && <div className={`panel-lateral-fondo${isClosing ? ' cerrando' : ''}`} onMouseDown={(e) => e.preventDefault()} onClick={cancelar} />}
    {/* Debajo de los diálogos (1055): la pregunta de cierre tiene que verse encima. */}
    <div
      ref={panelRef}
      role="dialog"
      aria-modal
      aria-labelledby={`${id}-titulo`}
      tabIndex={-1}
      onKeyDown={alTeclear}
      className={`panel-lateral${isClosing ? ' cerrando' : ''}`}
      style={{ position: mode, width: 'min(480px, 100vw)', zIndex: 1050 }}
    >
      {/* Header */}
      <div
        className="p-4 bg-white border-bottom"
      >
        <div className="d-flex justify-content-between align-items-start mb-2">
          <button
            type="button"
            className="btn btn-link text-secondary p-0 border-0 panel-lateral-cerrar"
            onClick={cancelar}
            aria-label="Cerrar sin registrar"
          >
            <i className="bi bi-x-lg fs-5" aria-hidden></i>
          </button>
        </div>

        <div className="d-flex align-items-center gap-3 mt-2">
          <div
            style={{
              width: '42px',
              height: '42px',
              borderRadius: '10px',
              backgroundColor: '#EEF3F8',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              flexShrink: 0,
            }}
          >
            <i className="bi bi-clipboard2-pulse-fill fs-5" style={{ color: '#1E3A5F' }}></i>
          </div>
          <div style={{ minWidth: 0 }}>
            <h2
              id={`${id}-titulo`}
              className="m-0 fw-bold text-break"
              style={{ color: '#1E3A5F', fontSize: '1.25rem' }}
            >
              {titulo}
            </h2>
            <p className="m-0 text-muted" style={{ fontSize: '0.85rem' }}>
              {displayName}
            </p>
          </div>
        </div>
      </div>

      {/* Body */}
      <div
        className="p-4 d-flex flex-column gap-4 panel-lateral-cuerpo app-scroll"
      >
        {/* Aviso: campos opcionales */}
        <div
          className="d-flex gap-3 align-items-start p-3 rounded-3"
          style={{
            backgroundColor: '#EEF3F8',
            border: '1px solid #CBD5E1',
            color: '#1E3A5F',
          }}
        >
          <i className="bi bi-info-circle-fill fs-5 mt-1" style={{ color: '#1E3A5F' }}></i>
          <p className="m-0" style={{ fontSize: '0.9rem' }}>
            {isReproductive ? (
              <>El celo ya quedó confirmado. La inseminación <strong>todavía no</strong>: se registra cuando guardás, y el animal pasa a <strong>Inseminada</strong>. Si cerrás antes, el animal sigue en Hoy como “Falta inseminar”
                hasta que cierre la ventana.</>
            ) : (
              <>La alerta ya fue confirmada. Registrar la intervención es <strong>opcional</strong> — podés cerrar sin
                completar nada. Si decidís registrarla, el <strong>tipo</strong> y la <strong>descripción</strong> son
                obligatorios.</>
            )}
          </p>
        </div>

        {/* Campo: Tipo */}
        {!isReproductive && (
        <div>
          <label
            htmlFor={`${id}-tipo`}
            className="h6 fw-bold mb-2 d-flex align-items-center gap-2"
            style={{ color: '#1E3A5F' }}
          >
            <i className="bi bi-tags"></i> Tipo de intervención <span style={{ color: '#B00000' }}>*</span>
          </label>
          <select
            id={`${id}-tipo`}
            className="form-select rounded-3"
            value={tipo}
            onChange={(e) => setTipo(e.target.value as TipoIntervencion | '')}
          >
            <option value="">Seleccioná un tipo...</option>
            {Object.entries(TIPO_LABELS).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </select>
          {tipo === 'INSEMINACION' && (
            <small className="text-muted d-block mt-2" style={{ fontSize: '0.875rem' }}>
              Se registrará el estado reproductivo del animal como <strong>Inseminada</strong>.
            </small>
          )}
        </div>
        )}

        {/* Campo: Estado de salud resultante (sólo revisión veterinaria) */}
        {tipo === 'REVISION_VETERINARIA' && (
          <div>
            <label
            htmlFor={`${id}-salud`}
              className="h6 fw-bold mb-2 d-flex align-items-center gap-2"
              style={{ color: '#1E3A5F' }}
            >
              <i className="bi bi-heart-pulse"></i> Estado de salud resultante
            </label>
            <select
              id={`${id}-salud`}
              className="form-select rounded-3"
              value={estadoSalud}
              onChange={(e) => setEstadoSalud(e.target.value as TipoEstadoSaludResultante | '')}
            >
              <option value="">Sin cambio de estado</option>
              {Object.entries(ESTADO_SALUD_LABELS).map(([value, label]) => (
                <option key={value} value={value}>
                  {label}
                </option>
              ))}
            </select>
            <small className="text-muted d-block mt-2" style={{ fontSize: '0.875rem' }}>
              Si lo indicás, se registra en el historial de salud del animal.
            </small>
          </div>
        )}

        {esInseminacion && (
          <div>
            <label
              htmlFor={`${id}-toro`}
              className="h6 fw-bold mb-2 d-flex align-items-center gap-2"
              style={{ color: '#1E3A5F' }}
            >
              <i className="bi bi-tag"></i> Toro o pajuela (opcional)
            </label>
            <input
              type="text"
              id={`${id}-toro`}
              className="form-control rounded-3"
              placeholder="Nombre o número"
              maxLength={100}
              value={toro}
              onChange={(e) => setToro(e.target.value)}
            />
          </div>
        )}

        {/* Campo: Descripción */}
        <div>
          <label
            htmlFor={`${id}-descripcion`}
            className="h6 fw-bold mb-2 d-flex align-items-center gap-2"
            style={{ color: '#1E3A5F' }}
          >
            <i className="bi bi-chat-left-text"></i> Descripción {esInseminacion ? '(opcional)' : <span style={{ color: '#B00000' }}>*</span>}
          </label>
          <div className="position-relative">
            <textarea
              id={`${id}-descripcion`}
              className="form-control rounded-3"
              rows={4}
              placeholder={esInseminacion ? 'Por ejemplo, quién inseminó...' : 'Qué se hizo: tratamiento, dosis, observaciones...'}
              value={descripcion}
              onChange={(e) => setDescripcion(e.target.value)}
              maxLength={500}
              style={{ resize: 'none', paddingRight: '15px', paddingBottom: '28px' }}
            />
            <small
              className="text-muted position-absolute"
              style={{ bottom: '10px', right: '15px', fontSize: '0.75rem' }}
            >
              {descripcion.length}/500
            </small>
          </div>
        </div>

        {/* Campo: Fecha y hora */}
        <div>
          <label
            htmlFor={`${id}-fecha`}
            className="h6 fw-bold mb-2 d-flex align-items-center gap-2"
            style={{ color: '#1E3A5F' }}
          >
            <i className="bi bi-calendar-event"></i> Fecha y hora
          </label>
          <input
            type="datetime-local"
            id={`${id}-fecha`}
            className="form-control rounded-3"
            value={fechaHora}
            max={ahoraLocal()}
            onChange={(e) => setFechaHora(e.target.value)}
            style={{ fontSize: '0.95rem', color: '#374151' }}
          />
          <small className="text-muted d-block mt-2" style={{ fontSize: '0.875rem' }}>
            Si no se indica, se registrará la fecha y hora actuales.
          </small>
        </div>

        {/* Error */}
        {error && (
          <div
            role="alert"
            className="d-flex align-items-center gap-2 p-3 rounded-3"
            style={{
              backgroundColor: '#FEF2F2',
              border: '1px solid #FECACA',
              color: '#B91C1C',
            }}
          >
            <i className="bi bi-exclamation-triangle-fill fs-5"></i>
            <span style={{ fontSize: '0.88rem' }}>{error}</span>
          </div>
        )}
      </div>

      {/* Footer */}
      <div
        className="p-4 bg-white border-top d-flex gap-3 panel-lateral-pie"
      >
        <Button
          variant="vigia-outline"
          className="flex-grow-1 px-2 py-2 d-flex justify-content-center align-items-center gap-2"
          onClick={cancelar}
          disabled={loading}
        >
          Cancelar
        </Button>

        <Button
          variant="vigia"
          className="flex-grow-1 px-2 py-2 d-flex justify-content-center align-items-center gap-2"
          onClick={handleSubmit}
          disabled={loading || incompleto}
          title={incompleto ? 'Completá el tipo y la descripción para registrar la intervención' : undefined}
        >
          {loading ? (
            <>
              <div className="spinner-border spinner-border-sm" role="status" />
              &nbsp;Registrando...
            </>
          ) : (
            <>
              <i className="bi bi-check2-circle"></i>
              {titulo}
            </>
          )}
        </Button>
      </div>
    </div>
    </>
  );
}
