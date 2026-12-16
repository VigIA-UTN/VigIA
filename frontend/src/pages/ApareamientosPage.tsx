import { useEffect, useRef, useState, type ReactNode } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { Col, Container, Form, Offcanvas, Row } from 'react-bootstrap';
import {
  getApareamiento, getApareamientos, getIndividuos,
  type Apareamiento, type IndividuoResumen, type Veredicto,
} from '../api/genealogiaApi';
import { useEstablecimientoStore } from '../store/establecimientoStore';
import { useAuthStore } from '../store/authStore';
import TorosExternosTab from '../components/TorosExternosTab';
import { mensajeDeError } from '../utils/errores';
import './AnimalDetailPage.css';
import './ApareamientosPage.css';

const VEREDICTO: Record<Veredicto, string> = { APTO: 'Apto', PRECAUCION: 'Precaución', EVITAR: 'Evitar' };
const FILTROS = ['TODOS', 'APTO', 'PRECAUCION', 'EVITAR'] as const;
/** Lo mínimo que se ve un skeleton (ranking al cambiar de vaca, detalle al cambiar de toro): que no sea un parpadeo. */
const SKELETON_MIN_MS = 150;
type Filtro = typeof FILTROS[number];

/** 0.125 -> "12,5 %". */
const porcentaje = (f: number) => `${(f * 100).toLocaleString('es-AR', { maximumFractionDigits: 2 })} %`;
/** "como medio hermanos" -> "Equivale a medio hermanos"; "sin parentesco conocido" -> "Sin parentesco conocido". */
const equivale = (r: string) => r.startsWith('como ') ? `Equivale a ${r.slice(5)}` : r.charAt(0).toUpperCase() + r.slice(1);
// ponytail: se lee en cada render, no escucha el resize; un hook con 'change' si hace falta en vivo.
const esMobile = () => window.matchMedia('(max-width: 767.98px)').matches;
const origen = (t: IndividuoResumen) => t.animalId === null ? 'Toro externo (IA)' : 'Del campo';

function VeredictoBadge({ veredicto }: { veredicto: Veredicto }) {
  return (
    <span className="apa-veredicto">
      <span className={`apa-dot apa-dot-${veredicto.toLowerCase()}`} aria-hidden="true" />
      {VEREDICTO[veredicto]}
    </span>
  );
}

/** Anima el alto cuando cambia lo de adentro (otro toro, llegan los ancestros) en vez de saltar. */
function AltoAnimado({ children }: { children: ReactNode }) {
  const interior = useRef<HTMLDivElement>(null);
  const [alto, setAlto] = useState<number>();
  useEffect(() => {
    const el = interior.current;
    if (!el || typeof ResizeObserver === 'undefined') return;
    const ro = new ResizeObserver(() => setAlto(el.offsetHeight));
    ro.observe(el);
    return () => ro.disconnect();
  }, []);
  return <div className="apa-alto" style={{ height: alto }}><div ref={interior}>{children}</div></div>;
}

/** Bloque gris que pulsa en el lugar de un dato que todavía no llegó; `w` y `h` como el dato real. */
function Skel({ w, h }: { w: string; h: string }) {
  return <span className="apa-skel apa-skel-bloque" style={{ width: w, height: h }} aria-hidden="true" />;
}

/**
 * Filas del ranking mientras se calcula: mismas celdas y clases que las reales (en mobile se acomodan igual como
 * tarjetas), con skeletons del tamaño de cada dato.
 */
function FilasSkeleton({ n }: { n: number }) {
  return (
    <>
      {Array.from({ length: n }, (_, i) => (
        <tr key={i} aria-hidden="true">
          <td className="apa-toro">
            <span className="apa-toro-btn"><Skel w="9rem" h="20px" /></span>
            <span className="apa-origen"><Skel w="6rem" h="14px" /></span>
          </td>
          <td className="apa-f">
            <span className="apa-f-numero"><Skel w="4rem" h="20px" /></span>
            <span className="apa-barra apa-skel" />
          </td>
          <td className="apa-badge">
            <span className="apa-veredicto"><Skel w="6rem" h="16px" /></span>
            <span className="apa-relacion"><Skel w="10rem" h="14px" /></span>
          </td>
        </tr>
      ))}
    </>
  );
}

/** Barra de 6px; `pct` de 0 a 100. */
function Barra({ pct, className }: { pct: number; className: string }) {
  return <span className="apa-barra"><span className={className} style={{ width: `${pct}%` }} /></span>;
}

/** Apareamientos: elegir una vaca y ver los toros candidatos, del menor F de la cría al mayor. */
export default function ApareamientosPage() {
  const establecimientoId = useEstablecimientoStore(s => s.selectedId);
  const [searchParams, setSearchParams] = useSearchParams();
  const rol = useAuthStore(s => s.rol);
  const vacaId = Number(searchParams.get('hembraId')) || null;
  const tab = searchParams.get('tab') === 'toros' ? 'toros' : 'ranking';
  // Sube con cada cambio en "Toros externos" o con "Reintentar": el ranking y el detalle se vuelven a pedir.
  const [version, setVersion] = useState(0);
  const [filtro, setFiltro] = useState<Filtro>('TODOS');

  const [vacas, setVacas] = useState<IndividuoResumen[]>([]);
  // Cada respuesta guarda para qué vaca es: al cambiar de vaca, la anterior deja de mostrarse sola.
  const [ranking, setRanking] = useState<{ vacaId: number; filas: Apareamiento[] } | null>(null);
  const [errorRanking, setErrorRanking] = useState<{ vacaId: number; mensaje: string } | null>(null);
  const [elegido, setElegido] = useState<{ vacaId: number; toroId: number } | null>(null);
  const [detalle, setDetalle] = useState<{ clave: string; datos: Apareamiento } | null>(null);
  const [errorDetalle, setErrorDetalle] = useState<{ clave: string; mensaje: string } | null>(null);

  useEffect(() => {
    if (!establecimientoId) return;
    let vigente = true;
    getIndividuos(establecimientoId, 'HEMBRA')
      .then(lista => { if (vigente) setVacas(lista.filter(i => i.animalId !== null && i.activo !== false)); })
      .catch(() => { if (vigente) setVacas([]); });
    return () => { vigente = false; };
  }, [establecimientoId]);

  useEffect(() => {
    if (!vacaId) return;
    let vigente = true;
    Promise.all([getApareamientos(vacaId), new Promise(r => setTimeout(r, SKELETON_MIN_MS))])
      .then(([filas]) => { if (vigente) { setRanking({ vacaId, filas }); setErrorRanking(null); } })
      .catch(err => { if (vigente) setErrorRanking({ vacaId, mensaje: mensajeDeError(err, 'No se pudo calcular el ranking.') }); });
    return () => { vigente = false; };
  }, [vacaId, version]);

  const toroId = elegido && elegido.vacaId === vacaId ? elegido.toroId : null;
  const clave = `${vacaId}-${toroId}`;
  useEffect(() => {
    if (!vacaId || !toroId) return;
    let vigente = true;
    const k = `${vacaId}-${toroId}`;
    // El skeleton queda al menos SKELETON_MIN_MS aunque el detalle llegue antes: que no sea un parpadeo.
    Promise.all([getApareamiento(vacaId, toroId), new Promise(r => setTimeout(r, SKELETON_MIN_MS))])
      .then(([datos]) => { if (vigente) setDetalle({ clave: k, datos }); })
      .catch(err => { if (vigente) setErrorDetalle({ clave: k, mensaje: mensajeDeError(err, 'No se pudo cargar el detalle.') }); });
    return () => { vigente = false; };
  }, [vacaId, toroId, version]);

  const filas = ranking?.vacaId === vacaId ? ranking.filas : null;
  const visibles = filas?.filter(f => filtro === 'TODOS' || f.veredicto === filtro) ?? [];
  const error = errorRanking?.vacaId === vacaId ? errorRanking.mensaje : null;
  // Cambiando de vaca: la tabla queda armada con skeletons, tantas filas como tenía la vaca anterior (3 a 8).
  const cargandoRanking = !!vacaId && !error && !filas;
  const filasSkeleton = Math.min(8, Math.max(3, ranking?.filas.length ?? 5));
  const vacaNombre = vacas.find(v => v.animalId === vacaId)?.nombre;
  const elegir = (id: number) => vacaId && setElegido({ vacaId, toroId: id });
  const cerrar = () => setElegido(null);
  const reintentar = () => { setErrorRanking(null); setVersion(v => v + 1); };
  const irA = (t: 'ranking' | 'toros') => {
    const params = new URLSearchParams(searchParams);
    if (t === 'toros') params.set('tab', 'toros'); else params.delete('tab');
    setSearchParams(params);
  };
  const mobile = esMobile();

  // Mientras llega el detalle se dibuja con la fila del ranking (trae todo menos los ancestros): el panel no salta.
  const datosDetalle = detalle?.clave === clave ? detalle.datos : filas?.find(f => f.toro.individuoId === toroId);
  const panelDetalle = (
    <section aria-label="Detalle del apareamiento" className="apa-detalle">
      <AltoAnimado>
        {!toroId ? (
          <p className="apa-hint">Seleccioná un toro para ver de dónde sale el número.</p>
        ) : datosDetalle ? (
          <div className="apa-detalle-cuerpo">
            <Detalle a={datosDetalle} vaca={vacaNombre} onCerrar={cerrar}
              error={errorDetalle?.clave === clave ? errorDetalle.mensaje : null} />
          </div>
        ) : errorDetalle?.clave === clave ? (
          <div role="alert" className="apa-estado apa-estado-error">{errorDetalle.mensaje}</div>
        ) : null}
      </AltoAnimado>
    </section>
  );

  return (
    <div className="vigia-page-container apa-page">
      <Container>
        <div className="apa-header">
          <h1 className="vigia-page-title">Apareamientos</h1>
        </div>

        <div className="animal-tabs-bar apa-tabs" role="tablist">
          <button type="button" role="tab" aria-selected={tab === 'ranking'}
            className={`animal-tab-btn${tab === 'ranking' ? ' active' : ''}`} onClick={() => irA('ranking')}>
            Ranking
          </button>
          <button type="button" role="tab" aria-selected={tab === 'toros'}
            className={`animal-tab-btn${tab === 'toros' ? ' active' : ''}`} onClick={() => irA('toros')}>
            Toros externos
          </button>
        </div>

        {/* key: al cambiar de pestaña el contenido entra con el mismo fade que la ficha del animal. */}
        <div key={tab} className="tab-content-animated">
        {tab === 'toros' ? (
          establecimientoId && (
            <TorosExternosTab establecimientoId={establecimientoId} rol={rol} onCambio={() => setVersion(v => v + 1)} />
          )
        ) : (<>
        <div className="apa-controles">
          <Form.Group controlId="apa-vaca" className="apa-vaca">
            <Form.Label>Vaca</Form.Label>
            <Form.Select value={vacaId ?? ''} onChange={e => {
              const params = new URLSearchParams(searchParams);
              if (e.target.value) params.set('hembraId', e.target.value); else params.delete('hembraId');
              setSearchParams(params);
            }}>
              <option value="">Seleccioná una vaca</option>
              {vacas.map(v => <option key={v.individuoId} value={v.animalId!}>{v.nombre}</option>)}
            </Form.Select>
          </Form.Group>
          {(cargandoRanking || (!error && filas && filas.length > 0)) && (
            <div role="group" aria-label="Filtrar por veredicto" className="apa-filtros">
              {FILTROS.map(k => (
                <button key={k} type="button" aria-pressed={filtro === k} onClick={() => setFiltro(k)}
                  disabled={!filas} className={`apa-filtro${filtro === k ? ' active' : ''}`}>
                  {k === 'TODOS' ? 'Todos' : VEREDICTO[k]}
                  <span className="apa-filtro-n">
                    {filas ? filas.filter(f => k === 'TODOS' || f.veredicto === k).length : <Skel w="0.8em" h="14px" />}
                  </span>
                </button>
              ))}
            </div>
          )}
        </div>

        {!vacaId ? (
          <div className="apa-estado">
            <strong>Seleccioná una vaca para empezar</strong>
            <span>Vas a ver los toros candidatos ordenados del menor al mayor F de la cría, con un veredicto para cada uno.</span>
          </div>
        ) : error ? (
          <div role="alert" className="apa-estado apa-estado-error">
            <strong>Error al calcular el ranking</strong>
            <span>{error} La vaca elegida se mantiene.</span>
            <button type="button" className="btn btn-vigia-success apa-boton" onClick={reintentar}>Reintentar</button>
          </div>
        ) : filas?.length === 0 ? (
          <div className="apa-estado">
            <strong>No hay toros candidatos para esta vaca</strong>
            <span>Cargá un toro de IA con semen disponible o registrá un macho del campo de 12 meses o más.</span>
            <button type="button" className="btn btn-vigia-success apa-boton" onClick={() => irA('toros')}>
              Ir a toros externos
            </button>
          </div>
        ) : (
          <Row className="g-4">
            <Col lg={7}>
              {/* Mientras carga es otra tabla (otro nombre accesible): las de las pruebas y los lectores esperan la real. */}
              <table className="apa-table" aria-label={filas ? 'Toros candidatos' : 'Cargando toros candidatos'}
                aria-busy={!filas}>
                <thead>
                  <tr>
                    <th>Toro</th>
                    <th>F de la cría</th>
                    <th>Veredicto</th>
                  </tr>
                </thead>
                <tbody>
                  {!filas && <FilasSkeleton n={filasSkeleton} />}
                  {visibles.map(f => (
                    <tr key={f.toro.individuoId} className={f.toro.individuoId === toroId ? 'apa-elegida' : undefined}
                      onClick={() => elegir(f.toro.individuoId)}>
                      <td className="apa-toro">
                        <button type="button" className="apa-toro-btn" onClick={() => elegir(f.toro.individuoId)}>
                          {f.toro.nombre}
                        </button>
                        <small className="apa-origen">{origen(f.toro)}</small>
                        {f.pedigriIncompleto && <small className="apa-incompleto">Pedigrí incompleto</small>}
                      </td>
                      <td className="apa-f">
                        <span className="apa-f-numero">{porcentaje(f.coeficiente)}</span>
                        {/* La barra llena es F = 25 % (padre e hija); mínimo 4 % para que se vea. */}
                        <Barra pct={Math.min(100, Math.max(4, f.coeficiente * 400))}
                          className={`apa-dot-${f.veredicto.toLowerCase()}`} />
                      </td>
                      <td className="apa-badge">
                        <VeredictoBadge veredicto={f.veredicto} />
                        <span className="apa-relacion">{equivale(f.relacion)}</span>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              {cargandoRanking && (
                <span role="status" className="visually-hidden">Calculando consanguinidad para {vacaNombre ?? 'la vaca'}…</span>
              )}
              {filas && visibles.length === 0 && <p className="apa-sin-resultados">No hay toros con ese veredicto para esta vaca.</p>}
            </Col>
            {!mobile && <Col lg={5}>{panelDetalle}</Col>}
          </Row>
        )}
        </>)}
        </div>
      </Container>

      {mobile && (
        <Offcanvas show={tab === 'ranking' && !!toroId} onHide={cerrar} placement="bottom" className="apa-sheet">
          <Offcanvas.Body>{panelDetalle}</Offcanvas.Body>
        </Offcanvas>
      )}
    </div>
  );
}

/**
 * `a.ancestrosComunes` en null: todavía no llegó el detalle (o falló: `error`). Mientras tanto la tarjeta queda
 * armada (títulos, aviso, barras) y los datos van como skeleton del mismo tamaño: al llegar, solo cambian los datos.
 */
function Detalle({ a, vaca, onCerrar, error }: {
  a: Apareamiento; vaca?: string; onCerrar: () => void; error: string | null;
}) {
  const ancestros = a.ancestrosComunes;
  const cargando = ancestros === null && !error;
  const completitud = [
    ['De la vaca', a.completitudVaca],
    ['Del toro', a.completitudToro],
  ] as const;
  return (
    <>
      <div className="apa-detalle-head">
        <div>
          {vaca && <span className="apa-detalle-vaca">{vaca} con</span>}
          <h2 className="apa-detalle-titulo" aria-busy={cargando}>
            {cargando ? <><span className="visually-hidden">{a.toro.nombre}</span><Skel w="10rem" h="24px" /></> : a.toro.nombre}
          </h2>
        </div>
        <button type="button" className="apa-cerrar" aria-label="Cerrar detalle" onClick={onCerrar}>
          <svg aria-hidden="true" width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor"
            strokeWidth="2.4" strokeLinecap="round"><path d="M6 6l12 12M18 6L6 18" /></svg>
        </button>
      </div>

      <div className="apa-detalle-f">
        <span className="apa-detalle-label">F de la cría</span>
        <div className="apa-detalle-f-fila">
          <span className="apa-detalle-numero">{cargando ? <Skel w="7rem" h="40px" /> : porcentaje(a.coeficiente)}</span>
          {cargando ? <Skel w="6rem" h="16px" /> : <VeredictoBadge veredicto={a.veredicto} />}
        </div>
        <span className="apa-detalle-relacion">{cargando ? <Skel w="14rem" h="14px" /> : equivale(a.relacion)}</span>
      </div>

      {a.pedigriIncompleto && (
        <div className="apa-aviso">
          <strong>Pedigrí incompleto.</strong> Uno de los dos no tiene padres cargados: un F bajo puede ser falta de datos.
        </div>
      )}

      <div className="apa-bloque">
        <h3 className="apa-subtitulo">Pedigrí conocido</h3>
        {completitud.map(([label, c]) => {
          const r = c.posibles ? c.conocidos / c.posibles : 0;
          return (
            <div key={label} className="apa-completitud">
              <span className="apa-completitud-fila">
                <span>{label}</span>
                <strong>{cargando ? <Skel w="3rem" h="12px" /> : `${c.conocidos}/${c.posibles}`}</strong>
              </span>
              <Barra pct={cargando ? 0 : r * 100} className={r < 0.5 ? 'apa-dot-precaucion' : 'apa-barra-navy'} />
            </div>
          );
        })}
      </div>

      <div className="apa-bloque">
        <h3 className="apa-subtitulo">Ancestros en común</h3>
        {ancestros === null ? (
          error ? (
            <p role="alert" className="apa-texto apa-texto-error mb-0">{error}</p>
          ) : (
            // Mismo alto que dos ancestros reales.
            <ul key="skeleton" aria-busy="true" aria-label="Cargando ancestros" className="list-unstyled apa-ancestros mb-0">
              {[0, 1].map(i => (
                <li key={i}>
                  <span className="apa-inicial apa-skel" />
                  <span className="apa-ancestro">
                    <span className="apa-skel apa-skel-linea" style={{ width: '9rem' }} />
                    <span className="apa-skel apa-skel-linea" style={{ width: '12rem' }} />
                  </span>
                </li>
              ))}
            </ul>
          )
        ) : ancestros.length === 0 ? (
          <p className="apa-texto mb-0">Ninguno en 6 generaciones.</p>
        ) : (
          <ul key="ancestros" className="list-unstyled apa-ancestros mb-0">
            {ancestros.map(c => (
              <li key={c.individuo.individuoId}>
                <span className="apa-inicial" aria-hidden="true">{c.individuo.nombre.match(/\p{L}/u)?.[0] ?? '·'}</span>
                <span className="apa-ancestro">
                  {c.individuo.animalId !== null
                    ? <Link to={`/animales/${c.individuo.animalId}?tab=genealogia`}>{c.individuo.nombre}</Link>
                    : <span className="fw-semibold">{c.individuo.nombre}</span>}
                  <small>
                    {c.generacionesVaca === 0 ? 'es la vaca' : `${c.generacionesVaca} gen. de la vaca`}
                    {' · '}
                    {c.generacionesToro === 0 ? 'es el toro' : `${c.generacionesToro} del toro`}
                  </small>
                </span>
              </li>
            ))}
          </ul>
        )}
      </div>
    </>
  );
}
