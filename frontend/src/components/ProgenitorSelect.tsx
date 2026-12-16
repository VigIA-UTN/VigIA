import { useEffect, useState } from 'react';
import { Form } from 'react-bootstrap';
import { getIndividuos, type IndividuoResumen } from '../api/genealogiaApi';

interface Props {
  establecimientoId: number | null;
  rol: 'MADRE' | 'PADRE';
  /** individuoId elegido; null es desconocido. */
  value: number | null;
  onChange: (individuoId: number | null) => void;
  /** El propio animal: no puede ser su progenitor. */
  excluirIndividuoId?: number | null;
}

/** Selector nativo de madre o padre: hembras o machos del establecimiento, con las bajas incluidas. */
export default function ProgenitorSelect({ establecimientoId, rol, value, onChange, excluirIndividuoId }: Props) {
  const esMadre = rol === 'MADRE';
  const [opciones, setOpciones] = useState<IndividuoResumen[]>([]);
  const [error, setError] = useState(false);

  useEffect(() => {
    if (!establecimientoId) return;
    let vigente = true;
    getIndividuos(establecimientoId, esMadre ? 'HEMBRA' : 'MACHO')
      .then(lista => { if (vigente) { setOpciones(lista); setError(false); } })
      .catch(() => { if (vigente) setError(true); });
    return () => { vigente = false; };
  }, [establecimientoId, esMadre]);

  return (
    <Form.Group className="mb-3" controlId={`progenitor-${rol.toLowerCase()}`}>
      <Form.Label>{esMadre ? 'Madre' : 'Padre'}</Form.Label>
      <Form.Select
        value={value ?? ''}
        onChange={e => onChange(e.target.value ? Number(e.target.value) : null)}
      >
        <option value="">{esMadre ? 'Desconocida' : 'Desconocido'}</option>
        {opciones
          .filter(o => o.individuoId !== excluirIndividuoId)
          .map(o => (
            <option key={o.individuoId} value={o.individuoId}>
              {o.activo === false ? `${o.nombre} (baja)` : o.nombre}
            </option>
          ))}
      </Form.Select>
      {error && <Form.Text className="text-danger">No se pudieron cargar las opciones.</Form.Text>}
    </Form.Group>
  );
}
