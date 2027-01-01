import { Modal, Button, CloseButton, Toast } from 'react-bootstrap';
import { showAviso, useDialogStore } from '../store/dialogStore';
import type { DialogVariant } from '../store/dialogStore';
import VigiaModal from './ui/VigiaModal';
import './DialogHost.css';

const ICONOS: Record<DialogVariant, { icon: string; color: string }> = {
  info: { icon: 'bi-info-circle-fill', color: '#4DD0E1' },
  success: { icon: 'bi-check-circle-fill', color: '#8CC63F' },
  error: { icon: 'bi-x-circle-fill', color: '#ff6b6b' },
  warning: { icon: 'bi-exclamation-triangle-fill', color: '#FFC700' },
};

const TITULOS_DEFAULT: Record<DialogVariant, string> = {
  info: 'Aviso',
  success: 'Listo',
  error: 'Error',
  warning: 'Confirmar acción',
};

export default function DialogHost() {
  return (
    <>
      <Dialogo />
      <Aviso />
    </>
  );
}

function Aviso() {
  const aviso = useDialogStore((s) => s.aviso);
  // La zona está siempre en la página: un lector de pantalla solo anuncia lo que cambia adentro.
  return (
    <div role="status" className="aviso-zona">
      {aviso && (
        <Toast key={aviso.id} onClose={() => showAviso(null)} delay={5000} autohide={!aviso.accion} role={undefined}
          aria-live={undefined} className="undo-toast">
          <Toast.Body>
            <div className="d-flex align-items-center justify-content-between gap-3">
              <span><i className="bi bi-check-circle-fill me-2" aria-hidden />{aviso.texto}</span>
              {aviso.accion && <CloseButton variant="white" aria-label="Cerrar aviso" onClick={() => showAviso(null)} />}
            </div>
            {aviso.accion && (
              <Button variant="vigia" size="sm" className="w-100 mt-3 text-truncate" autoFocus
                onClick={() => { showAviso(null); aviso.accion!.alPresionar(); }}>
                {aviso.accion.texto}
              </Button>
            )}
          </Toast.Body>
        </Toast>
      )}
    </div>
  );
}

function Dialogo() {
  const dialog = useDialogStore((s) => s.queue[0]);
  const close = useDialogStore((s) => s.close);

  if (!dialog) return null;

  const variant: DialogVariant = dialog.variant ?? (dialog.kind === 'confirm' ? 'warning' : 'info');
  const { icon, color } = ICONOS[variant];
  const titulo = dialog.title ?? TITULOS_DEFAULT[variant];
  const esConfirm = dialog.kind === 'confirm';

  // Cerrar con la X, Esc o click afuera equivale a "Cancelar" en un confirm
  const handleHide = () => close(dialog.id, false);

  return (
    <VigiaModal key={dialog.id} show onHide={handleHide} title={titulo} backdrop={esConfirm ? 'static' : true}>
      <Modal.Body>
        <div className="text-center">
          <i className={`bi ${icon} dialog-vigia-icon`} style={{ color }} />
          <p className="dialog-vigia-message mb-0">{dialog.message}</p>
        </div>
      </Modal.Body>
      <Modal.Footer>
        {esConfirm ? (
          <>
            {/* Si no se puede deshacer, Enter sin leer no tiene que ejecutarlo */}
            <Button variant="vigia-cancel" onClick={handleHide} autoFocus={dialog.danger}>
              {dialog.cancelText ?? 'Cancelar'}
            </Button>
            <Button
              variant={dialog.danger ? 'vigia-danger' : 'vigia'}
              onClick={() => close(dialog.id, true)}
              autoFocus={!dialog.danger}
            >
              {dialog.confirmText ?? 'Confirmar'}
            </Button>
          </>
        ) : (
          <Button variant="vigia" onClick={() => close(dialog.id, true)} autoFocus>
            {dialog.confirmText ?? 'Aceptar'}
          </Button>
        )}
      </Modal.Footer>
    </VigiaModal>
  );
}
