import { useId, type ReactNode } from 'react';
import { Modal, type ModalProps } from 'react-bootstrap';

interface Props extends Omit<ModalProps, 'title'> {
  title: ReactNode;
  closeButton?: boolean;
  children: ReactNode;
}

/**
 * Modal navy de formularios y confirmaciones. Adentro van Modal.Body y Modal.Footer, como siempre; los botones del
 * footer se reparten el ancho solos. Para una pregunta simple alcanza con `showConfirm` (store/dialogStore).
 */
export default function VigiaModal({ title, closeButton = true, dialogClassName = '', children, ...props }: Props) {
  const tituloId = useId();
  return (
    <Modal centered aria-labelledby={tituloId} {...props} dialogClassName={`modal-vigia ${dialogClassName}`.trim()}>
      <Modal.Header closeButton={closeButton}>
        <Modal.Title id={tituloId}>{title}</Modal.Title>
      </Modal.Header>
      {children}
    </Modal>
  );
}
