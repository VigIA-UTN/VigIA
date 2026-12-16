import { useEffect, useId, useState } from 'react';
import { Button, Form } from 'react-bootstrap';
import { getExternos, getIndividuos, type Externo, type IndividuoResumen } from '../api/genealogiaApi';
import { mensajeDeError } from '../utils/errores';
import ExternoFormModal from './ExternoFormModal';

interface Props {
  establecimientoId: number | null;
  rol: 'MADRE' | 'PADRE';
  /** individuoId elegido; null es desconocido. */
  value: number | null;
  onChange: (individuoId: number | null) => void;
  /** El propio animal: no puede ser su progenitor. */
  excluirIndividuoId?: number | null;
  /** "Registrar externo" y "Editar externo" (productor y veterinario). */
  permitirRegistrar?: boolean;
}

/** Selector nativo de madre o padre: hembras o machos del establecimiento (bajas incluidas) y externos. */
export default function ProgenitorSelect({
  establecimientoId, rol, value, onChange, excluirIndividuoId, permitirRegistrar = true,
}: Props) {
  const esMadre = rol === 'MADRE';
  // Único: el modal de externos tiene sus propios selectores de madre y padre, abiertos a la vez que estos.
  const id = useId();
  const [opciones, setOpciones] = useState<IndividuoResumen[]>([]);
  const [recargas, setRecargas] = useState(0);
  const [error, setError] = useState<string | null>(null);
  // undefined: modal cerrado; null: registrar uno nuevo; Externo: editar ese.
  const [externoModal, setExternoModal] = useState<Externo | null | undefined>(undefined);

  useEffect(() => {
    if (!establecimientoId) return;
    let vigente = true;
    getIndividuos(establecimientoId, esMadre ? 'HEMBRA' : 'MACHO')
      .then(lista => { if (vigente) { setOpciones(lista); setError(null); } })
      .catch(() => { if (vigente) setError('No se pudieron cargar las opciones.'); });
    return () => { vigente = false; };
  }, [establecimientoId, esMadre, recargas]);

  const visibles = opciones.filter(o => o.individuoId !== excluirIndividuoId);
  const propios = visibles.filter(o => o.animalId !== null);
  const externos = visibles.filter(o => o.animalId === null);
  const elegidoEsExterno = externos.some(o => o.individuoId === value);

  const editarElegido = async () => {
    try {
      // ponytail: trae todos los externos para editar uno; un GET /externos/{id} si la lista crece mucho.
      const externo = (await getExternos(establecimientoId!)).find(e => e.id === value);
      if (externo) setExternoModal(externo);
    } catch (err) {
      setError(mensajeDeError(err, 'No se pudo abrir el externo.'));
    }
  };

  const opcion = (o: IndividuoResumen) => (
    <option key={o.individuoId} value={o.individuoId}>
      {o.activo === false ? `${o.nombre} (baja)` : o.nombre}
    </option>
  );

  return (
    <Form.Group className="mb-3" controlId={`progenitor-${rol.toLowerCase()}${id}`}>
      <Form.Label>{esMadre ? 'Madre' : 'Padre'}</Form.Label>
      <Form.Select
        value={value ?? ''}
        onChange={e => onChange(e.target.value ? Number(e.target.value) : null)}
      >
        <option value="">{esMadre ? 'Desconocida' : 'Desconocido'}</option>
        {propios.length > 0 && <optgroup label="Del establecimiento">{propios.map(opcion)}</optgroup>}
        {externos.length > 0 && <optgroup label="Externos">{externos.map(opcion)}</optgroup>}
      </Form.Select>
      {error && <Form.Text className="text-danger">{error}</Form.Text>}
      {permitirRegistrar && establecimientoId && (
        <div className="d-flex gap-3">
          <Button variant="link" size="sm" className="p-0" onClick={() => setExternoModal(null)}>
            Registrar externo
          </Button>
          {elegidoEsExterno && (
            <Button variant="link" size="sm" className="p-0" onClick={editarElegido}>Editar externo</Button>
          )}
        </div>
      )}
      {permitirRegistrar && establecimientoId && (
        <ExternoFormModal
          show={externoModal !== undefined}
          establecimientoId={establecimientoId}
          externo={externoModal}
          sexo={esMadre ? 'HEMBRA' : 'MACHO'}
          onHide={() => setExternoModal(undefined)}
          onSaved={guardado => {
            setExternoModal(undefined);
            setRecargas(n => n + 1);
            onChange(guardado.id);
          }}
        />
      )}
    </Form.Group>
  );
}
