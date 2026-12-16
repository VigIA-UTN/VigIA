import { useState } from 'react';
import { Alert, Button, Form, Modal, Spinner } from 'react-bootstrap';
import type { Sexo } from '../api/animalesApi';
import { crearExterno, editarExterno, type Externo } from '../api/genealogiaApi';
import { hoyIso } from '../utils/fechas';
import { mensajeDeError } from '../utils/errores';
import ProgenitorSelect from './ProgenitorSelect';
import '../pages/AnimalesPage.css'; // estilo navy de "Nuevo Animal" (modal-nuevo-animal, btn-guardar-animal)

interface Props {
  show: boolean;
  establecimientoId: number;
  /** Para editar; sin él, registra uno nuevo. */
  externo?: Externo | null;
  /** Fija el sexo: lo abrió el selector de madre o de padre. */
  sexo?: Sexo;
  onHide: () => void;
  onSaved: (externo: Externo) => void;
}

/**
 * "Registrar externo": toro de IA o ancestro que nunca estuvo en el campo. Productor y veterinario.
 * Se abre encima de otro modal: no usa <form>, porque un submit adentro de un portal burbujea
 * por el árbol de React hasta el formulario de afuera.
 */
export default function ExternoFormModal({ show, onHide, externo, ...resto }: Props) {
  return (
    <Modal show={show} onHide={onHide} centered className="modal-apilado" backdropClassName="modal-apilado-backdrop"
      dialogClassName="modal-nuevo-animal" aria-labelledby="externo-modal-titulo">
      <Modal.Header closeButton>
        <Modal.Title id="externo-modal-titulo">{externo ? 'Editar externo' : 'Registrar externo'}</Modal.Title>
      </Modal.Header>
      <Formulario externo={externo} {...resto} />
    </Modal>
  );
}

const nulo = (s: string) => s.trim() || null;

function Formulario({ establecimientoId, externo, sexo: sexoFijo, onSaved }: Omit<Props, 'show' | 'onHide'>) {
  const [nombre, setNombre] = useState(externo?.nombre ?? '');
  const [codigoNaab, setCodigoNaab] = useState(externo?.codigoNaab ?? '');
  const [registro, setRegistro] = useState(externo?.registro ?? '');
  const [sexo, setSexo] = useState<Sexo>(sexoFijo ?? externo?.sexo ?? 'MACHO');
  const [raza, setRaza] = useState(externo?.raza ?? '');
  const [fechaNacimiento, setFechaNacimiento] = useState(externo?.fechaNacimiento ?? '');
  const [madreId, setMadreId] = useState<number | null>(externo?.madre?.individuoId ?? null);
  const [padreId, setPadreId] = useState<number | null>(externo?.padre?.individuoId ?? null);
  const [disponibleServicio, setDisponibleServicio] = useState(externo?.disponibleServicio ?? false);
  const [error, setError] = useState<string | null>(null);
  const [guardando, setGuardando] = useState(false);

  const guardar = async () => {
    setGuardando(true);
    setError(null);
    const data = {
      nombre: nombre.trim(), codigoNaab: nulo(codigoNaab), registro: nulo(registro), sexo, raza: nulo(raza),
      fechaNacimiento: fechaNacimiento || null, madreId, padreId,
      disponibleServicio: sexo === 'MACHO' && disponibleServicio,
    };
    try {
      onSaved(externo ? await editarExterno(externo.id, data) : await crearExterno(establecimientoId, data));
    } catch (err) {
      setError(mensajeDeError(err, 'No se pudo guardar el externo.'));
    } finally {
      setGuardando(false);
    }
  };

  return (
    <>
      <Modal.Body>
        {error && <Alert variant="danger">{error}</Alert>}
        <Form.Group className="mb-3" controlId="externo-nombre">
          <Form.Label>Nombre*</Form.Label>
          <Form.Control value={nombre} onChange={e => setNombre(e.target.value)} maxLength={255} placeholder="Ej: Toro IA" />
        </Form.Group>
        <Form.Group className="mb-3" controlId="externo-naab">
          <Form.Label>Código NAAB</Form.Label>
          <Form.Control value={codigoNaab} onChange={e => setCodigoNaab(e.target.value)} maxLength={30} placeholder="Ej: 7HO12345" />
        </Form.Group>
        <Form.Group className="mb-3" controlId="externo-registro">
          <Form.Label>Registro</Form.Label>
          <Form.Control value={registro} onChange={e => setRegistro(e.target.value)} maxLength={100} />
        </Form.Group>
        <Form.Group className="mb-3" controlId="externo-sexo">
          <Form.Label>Sexo</Form.Label>
          <Form.Select value={sexo} onChange={e => setSexo(e.target.value as Sexo)} disabled={!!sexoFijo}>
            <option value="HEMBRA">Hembra</option>
            <option value="MACHO">Macho</option>
          </Form.Select>
        </Form.Group>
        <Form.Group className="mb-3" controlId="externo-raza">
          <Form.Label>Raza</Form.Label>
          <Form.Control value={raza} onChange={e => setRaza(e.target.value)} maxLength={255} placeholder="Ej: Holstein" />
        </Form.Group>
        <Form.Group className="mb-3" controlId="externo-nacimiento">
          <Form.Label>Fecha de nacimiento</Form.Label>
          <Form.Control type="date" max={hoyIso()} value={fechaNacimiento} onChange={e => setFechaNacimiento(e.target.value)} />
        </Form.Group>
        {/* Sin "Registrar externo" adentro: el ancestro se registra antes, no en un tercer modal. */}
        <ProgenitorSelect establecimientoId={establecimientoId} rol="MADRE" value={madreId} onChange={setMadreId}
          excluirIndividuoId={externo?.id} permitirRegistrar={false} />
        <ProgenitorSelect establecimientoId={establecimientoId} rol="PADRE" value={padreId} onChange={setPadreId}
          excluirIndividuoId={externo?.id} permitirRegistrar={false} />
        {sexo === 'MACHO' && (
          <Form.Check id="externo-servicio" type="checkbox" label="Disponible para servicio (hay semen)"
            checked={disponibleServicio} onChange={e => setDisponibleServicio(e.target.checked)} />
        )}
      </Modal.Body>
      <Modal.Footer>
        {/* Como "Nuevo Animal": un solo botón ancho; se cancela con la X. */}
        <Button className="btn-guardar-animal" onClick={guardar} disabled={guardando || !nombre.trim()}>
          {guardando ? <Spinner as="span" animation="border" size="sm" /> : 'Guardar'}
        </Button>
      </Modal.Footer>
    </>
  );
}
