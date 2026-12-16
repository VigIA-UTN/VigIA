import { useState } from 'react';
import { Alert, Button, Modal, Spinner } from 'react-bootstrap';
import type { AnimalResponse } from '../api/animalesApi';
import { editarProgenitores } from '../api/genealogiaApi';
import { mensajeDeError } from '../utils/errores';
import ProgenitorSelect from './ProgenitorSelect';

interface Props {
  show: boolean;
  animal: AnimalResponse;
  onHide: () => void;
  onSaved: (actualizado: AnimalResponse) => void;
}

/** "Editar progenitores" de la ficha: productor y veterinario. Las reglas las valida el servidor. */
export default function ProgenitoresModal({ show, animal, onHide, onSaved }: Props) {
  // El Modal desmonta su contenido al cerrarse: cada vez que se abre, el formulario arranca de los progenitores actuales.
  return (
    <Modal show={show} onHide={onHide} centered>
      <Modal.Header closeButton>
        <Modal.Title>Editar progenitores</Modal.Title>
      </Modal.Header>
      <Formulario animal={animal} onHide={onHide} onSaved={onSaved} />
    </Modal>
  );
}

function Formulario({ animal, onHide, onSaved }: Omit<Props, 'show'>) {
  const [madreId, setMadreId] = useState<number | null>(animal.madre?.individuoId ?? null);
  const [padreId, setPadreId] = useState<number | null>(animal.padre?.individuoId ?? null);
  const [error, setError] = useState<string | null>(null);
  const [guardando, setGuardando] = useState(false);

  const guardar = async () => {
    setGuardando(true);
    setError(null);
    try {
      onSaved(await editarProgenitores(animal.id, { madreId, padreId }));
    } catch (err) {
      setError(mensajeDeError(err, 'No se pudieron guardar los progenitores.'));
    } finally {
      setGuardando(false);
    }
  };

  return (
    <>
      <Modal.Body>
        {error && <Alert variant="danger">{error}</Alert>}
        <ProgenitorSelect establecimientoId={animal.establecimientoId} rol="MADRE" value={madreId}
          onChange={setMadreId} excluirIndividuoId={animal.individuoId} />
        <ProgenitorSelect establecimientoId={animal.establecimientoId} rol="PADRE" value={padreId}
          onChange={setPadreId} excluirIndividuoId={animal.individuoId} />
      </Modal.Body>
      <Modal.Footer>
        <Button variant="secondary" onClick={onHide} disabled={guardando}>Cancelar</Button>
        <Button className="btn-vigia-success" onClick={guardar} disabled={guardando}>
          {guardando ? <Spinner as="span" animation="border" size="sm" /> : 'Guardar'}
        </Button>
      </Modal.Footer>
    </>
  );
}
