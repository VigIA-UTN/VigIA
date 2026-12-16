import { useEffect, useState } from 'react';
import { Alert, Button } from 'react-bootstrap';
import { editarExterno, getExternos, type Externo } from '../api/genealogiaApi';
import { mensajeDeError } from '../utils/errores';
import ExternoFormModal from './ExternoFormModal';

interface Props {
  establecimientoId: number;
  rol: string | null | undefined;
  /** Algo cambió: el ranking se tiene que recalcular. */
  onCambio: () => void;
}

/**
 * "Toros externos" de Apareamientos: los toros de IA (y los históricos) del establecimiento. Productor y veterinario
 * registran, editan y prenden o apagan "disponible para servicio", que es lo que los pone en el ranking; apagarlo no
 * los saca de ningún árbol. El campero solo mira.
 */
export default function TorosExternosTab({ establecimientoId, rol, onCambio }: Props) {
  const puedeEditar = rol === 'PRODUCTOR' || rol === 'VETERINARIO';
  const [toros, setToros] = useState<Externo[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [recargas, setRecargas] = useState(0);
  // undefined: modal cerrado; null: registrar uno nuevo; Externo: editar ese.
  const [enModal, setEnModal] = useState<Externo | null | undefined>(undefined);
  const [guardando, setGuardando] = useState<number | null>(null);

  useEffect(() => {
    let vigente = true;
    getExternos(establecimientoId)
      .then(lista => { if (vigente) { setToros(lista.filter(e => e.sexo === 'MACHO')); setError(null); } })
      .catch(err => { if (vigente) setError(mensajeDeError(err, 'No se pudieron cargar los toros externos.')); });
    return () => { vigente = false; };
  }, [establecimientoId, recargas]);

  const cambio = () => { setRecargas(n => n + 1); onCambio(); };

  // Optimista: el switch cambia al clic (sin esperar la API ni recargar la lista) y vuelve atrás si falla.
  const alternarDisponible = async (t: Externo) => {
    const poner = (disponibleServicio: boolean) =>
      setToros(ts => ts && ts.map(x => x.id === t.id ? { ...x, disponibleServicio } : x));
    poner(!t.disponibleServicio);
    setGuardando(t.id);
    setError(null);
    try {
      await editarExterno(t.id, {
        nombre: t.nombre, codigoNaab: t.codigoNaab, registro: t.registro, sexo: t.sexo, raza: t.raza,
        fechaNacimiento: t.fechaNacimiento, madreId: t.madre?.individuoId ?? null,
        padreId: t.padre?.individuoId ?? null, disponibleServicio: !t.disponibleServicio,
      });
      onCambio();
    } catch (err) {
      poner(t.disponibleServicio);
      setError(mensajeDeError(err, 'No se pudo guardar el cambio.'));
    } finally {
      setGuardando(null);
    }
  };

  return (
    <>
      {puedeEditar && (
        <div className="apa-toros-header">
          <Button className="btn-vigia-success" onClick={() => setEnModal(null)}>
            <i className="bi bi-plus-lg me-1" /> Registrar toro
          </Button>
        </div>
      )}
      {error && <Alert variant="danger">{error}</Alert>}

      <div className="vigia-table-wrapper">
        <table className="vigia-table apa-toros-table" aria-label="Toros externos">
          <thead>
            <tr>
              <th>Toro</th>
              <th>Código NAAB</th>
              <th>Padre</th>
              <th className="apa-toros-disponible">Disponible</th>
              {puedeEditar && <th className="apa-toros-acciones" aria-label="Acciones" />}
            </tr>
          </thead>
          <tbody>
            {!toros ? (
              <tr><td colSpan={5} className="text-center py-4 text-muted">Cargando toros...</td></tr>
            ) : toros.length === 0 ? (
              <tr>
                <td colSpan={5} className="text-center py-4 text-muted">
                  No hay toros externos cargados.{puedeEditar && ' Registrá un toro de IA con su código NAAB.'}
                </td>
              </tr>
            ) : toros.map(t => (
              <tr key={t.id}>
                <td className="apa-toros-nombre">
                  <span className="fw-semibold">{t.nombre}</span>
                  {t.raza && <small className="text-muted"> · {t.raza}</small>}
                </td>
                <td className="apa-toros-naab" data-label="NAAB">{t.codigoNaab ?? '—'}</td>
                <td className="apa-toros-padre" data-label="Padre">{t.padre?.nombre ?? '—'}</td>
                <td className="apa-toros-disponible">
                  {puedeEditar ? (
                    // Checkbox nativo invisible encima del dibujo: el punto se estira al moverse (ver .apa-switch).
                    <label className="apa-switch">
                      <input type="checkbox" checked={t.disponibleServicio} disabled={guardando === t.id}
                        onChange={() => alternarDisponible(t)} aria-label={`Disponible para servicio: ${t.nombre}`} />
                      <span className="apa-switch-track" aria-hidden="true"><span className="apa-switch-dot" /></span>
                    </label>
                  ) : (t.disponibleServicio ? 'Sí' : 'No')}
                </td>
                {puedeEditar && (
                  <td className="apa-toros-acciones">
                    <Button variant="link" className="apa-toros-editar text-secondary" onClick={() => setEnModal(t)}
                      aria-label={`Editar ${t.nombre}`} title="Editar">
                      <i className="bi bi-pencil fs-5" aria-hidden="true" />
                    </Button>
                  </td>
                )}
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      {puedeEditar && (
        <ExternoFormModal show={enModal !== undefined} establecimientoId={establecimientoId} externo={enModal}
          sexo="MACHO" onHide={() => setEnModal(undefined)}
          onSaved={() => { setEnModal(undefined); cambio(); }} />
      )}
    </>
  );
}
