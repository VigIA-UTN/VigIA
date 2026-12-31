import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Alert, Button, Card, Col, Form, Row } from 'react-bootstrap';
import type { AnimalResponse } from '../api/animalesApi';
import { getArbol, getExternos, type ArbolGenealogico, type Externo, type IndividuoResumen, type NodoArbol } from '../api/genealogiaApi';
import ExternoFormModal from '../components/ExternoFormModal';
import ProgenitoresModal from '../components/ProgenitoresModal';
import SexoIcono from '../components/SexoIcono';
import PageSpinner from '../components/ui/PageSpinner';
import { mensajeDeError } from '../utils/errores';
import './AnimalDetailPage.css';
import './GenealogiaTab.css';

const ETIQUETAS = ['Padres', 'Abuelos', 'Bisabuelos', 'Tatarabuelos', '5.ª generación', '6.ª generación'];
const esMobile = () => window.matchMedia('(max-width: 767.98px)').matches;
const enlace = (animalId: number) => `/animales/${animalId}?tab=genealogia`;

interface Props {
  animal: AnimalResponse;
  rol: string | null | undefined;
  onAnimalUpdated: (a: AnimalResponse) => void;
}

/** Pestaña Genealogía: árbol de 1 a 6 generaciones, completitud del pedigrí y descendencia. */
export default function GenealogiaTab({ animal, rol, onAnimalUpdated }: Props) {
  const puedeEditar = rol === 'PRODUCTOR' || rol === 'VETERINARIO';
  const [generaciones, setGeneraciones] = useState(() => (esMobile() ? 3 : 4));
  const [arbol, setArbol] = useState<ArbolGenealogico | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [recargas, setRecargas] = useState(0);
  const [showProgenitores, setShowProgenitores] = useState(false);
  const [externo, setExterno] = useState<Externo | null>(null);

  useEffect(() => {
    let vigente = true;
    getArbol(animal.id, generaciones)
      .then(a => { if (vigente) { setArbol(a); setError(null); } })
      .catch(err => { if (vigente) setError(mensajeDeError(err, 'No se pudo cargar el árbol genealógico.')); });
    return () => { vigente = false; };
  }, [animal.id, generaciones, recargas]);

  const abrirExterno = async (individuoId: number) => {
    try {
      // ponytail: trae todos los externos para abrir uno; un GET /externos/{id} si la lista crece mucho.
      const encontrado = (await getExternos(animal.establecimientoId)).find(e => e.id === individuoId);
      if (encontrado) setExterno(encontrado);
    } catch (err) {
      setError(mensajeDeError(err, 'No se pudo abrir el registro externo.'));
    }
  };
  const recargar = () => setRecargas(n => n + 1);

  return (
    <>
      <Card className="shadow-sm border-0 animal-card mb-4">
        <Card.Body className="p-4">
          <div className="gt-encabezado">
            <h4 className="section-title mb-0">Árbol genealógico</h4>
            <div className="gt-controles">
              {animal.sexo === 'HEMBRA' && (
                <Link to={`/apareamientos?hembraId=${animal.id}`} className="btn btn-sm btn-vigia">
                  <i className="bi bi-shuffle me-2" />Evaluar apareamiento
                </Link>
              )}
              <Form.Group controlId="gt-generaciones" className="gt-generaciones">
                <Form.Label>Generaciones</Form.Label>
                <Form.Select size="sm" value={generaciones} onChange={e => setGeneraciones(Number(e.target.value))}>
                  {[1, 2, 3, 4, 5, 6].map(g => <option key={g} value={g}>{g}</option>)}
                </Form.Select>
              </Form.Group>
              {puedeEditar && (
                <Button variant="outline-secondary" size="sm" onClick={() => setShowProgenitores(true)}>
                  <i className="bi bi-diagram-3 me-2" />Editar progenitores
                </Button>
              )}
            </div>
          </div>
          {error && <Alert variant="danger">{error}</Alert>}
          {!arbol ? (
            !error && <PageSpinner size="sm" className="py-4" />
          ) : (
            // Solo el árbol se desplaza de costado: con 6 generaciones no entra ni en desktop.
            <section className="gt-arbol" aria-label="Árbol genealógico" tabIndex={0}>
              <Rama nodo={arbol.raiz} generacion={0} max={arbol.generaciones}
                onExterno={puedeEditar ? abrirExterno : undefined} />
            </section>
          )}
        </Card.Body>
      </Card>

      {arbol && (
        <Row className="g-4 mb-4">
          <Col md={6}>
            <Card className="shadow-sm border-0 animal-card h-100">
              <Card.Body className="p-4">
                <h5 className="section-title mb-3">Pedigrí conocido</h5>
                <ul className="list-unstyled gt-completitud mb-0">
                  {arbol.completitud.map(c => (
                    <li key={c.generacion}>
                      <span>{ETIQUETAS[c.generacion - 1]}</span>
                      <span className="gt-barra" aria-hidden="true">
                        <span style={{ width: `${(100 * c.conocidos) / c.posibles}%` }} />
                      </span>
                      <span className="gt-cuenta">{c.conocidos}/{c.posibles}</span>
                    </li>
                  ))}
                </ul>
              </Card.Body>
            </Card>
          </Col>
          <Col md={6}>
            <Card className="shadow-sm border-0 animal-card h-100">
              <Card.Body className="p-4">
                <h5 className="section-title mb-3">Descendencia</h5>
                {arbol.descendencia.length === 0 ? (
                  <p className="text-muted mb-0">Sin descendencia registrada.</p>
                ) : (
                  <ul className="list-unstyled gt-descendencia mb-0" aria-label="Descendencia">
                    {arbol.descendencia.map(d => (
                      <li key={d.individuoId}>
                        {d.sexo && <SexoIcono sexo={d.sexo} />}
                        {d.animalId !== null
                          ? <Link to={enlace(d.animalId)}>{d.nombre}{d.activo === false && ' (baja)'}</Link>
                          : <span>{d.nombre}</span>}
                      </li>
                    ))}
                  </ul>
                )}
              </Card.Body>
            </Card>
          </Col>
        </Row>
      )}

      <ProgenitoresModal show={showProgenitores} animal={animal} onHide={() => setShowProgenitores(false)}
        onSaved={actualizado => { onAnimalUpdated(actualizado); setShowProgenitores(false); recargar(); }} />
      <ExternoFormModal show={externo !== null} establecimientoId={animal.establecimientoId} externo={externo}
        onHide={() => setExterno(null)} onSaved={() => { setExterno(null); recargar(); }} />
    </>
  );
}

interface RamaProps {
  nodo: NodoArbol;
  generacion: number;
  max: number;
  onExterno?: (individuoId: number) => void;
}

/** Un individuo y, a su derecha, sus padres. Un progenitor desconocido es una caja punteada, sin subárbol. */
function Rama({ nodo, generacion, max, onExterno }: RamaProps) {
  return (
    <div className="gt-rama">
      <Caja individuo={nodo.individuo} raiz={generacion === 0} onExterno={onExterno} />
      {generacion < max && (
        <div className="gt-padres">
          {nodo.madre
            ? <Rama nodo={nodo.madre} generacion={generacion + 1} max={max} onExterno={onExterno} />
            : <Hueco texto="Desconocida" />}
          {nodo.padre
            ? <Rama nodo={nodo.padre} generacion={generacion + 1} max={max} onExterno={onExterno} />
            : <Hueco texto="Desconocido" />}
        </div>
      )}
    </div>
  );
}

function Hueco({ texto }: { texto: string }) {
  return <div className="gt-rama"><div className="gt-caja gt-caja-desconocida">{texto}</div></div>;
}

function Caja({ individuo, raiz, onExterno }: { individuo: IndividuoResumen; raiz: boolean; onExterno?: (id: number) => void }) {
  const contenido = (
    <>
      <span className="gt-nombre">{individuo.nombre}</span>
      {individuo.activo === false && <small className="gt-detalle"> (baja)</small>}
      {individuo.animalId === null && <small className="gt-detalle">Externo</small>}
    </>
  );
  if (raiz) return <div className="gt-caja gt-caja-raiz">{contenido}</div>;
  if (individuo.animalId !== null) return <Link className="gt-caja" to={enlace(individuo.animalId)}>{contenido}</Link>;
  if (onExterno) {
    return (
      <button type="button" className="gt-caja gt-caja-externa" onClick={() => onExterno(individuo.individuoId)}>
        {contenido}
      </button>
    );
  }
  return <div className="gt-caja gt-caja-externa">{contenido}</div>;
}
