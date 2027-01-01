import type { CSSProperties, ReactNode } from 'react';

/** Un texto: la barra mide lo que las letras (`letra`, el alto del renglón) y va al medio de `alto`, que suma el aire de alrededor. */
const Linea = ({ ancho, alto = 21, letra = Math.min(alto, 21) }: { ancho: number | string; alto?: number; letra?: number }) => (
    <span className="dash-hueso" style={{ width: ancho, height: letra * 0.64, marginBlock: (alto - letra * 0.64) / 2 }} />
);
/** Algo con cuerpo: mapa, gráfico, barra. */
const Bloque = ({ alto, ancho = '100%' }: { alto: number; ancho?: number | string }) => (
    <span className="dash-hueso" style={{ width: ancho, height: alto }} />
);

const repetir = (n: number, fila: (i: number) => ReactNode) => Array.from({ length: n }, (_, i) => fila(i));

/** `plegable`: en el celular arranca cerrada, así que solo se ve el título. */
function Card({ titulo, plegable, children }: { titulo: number; plegable?: boolean; children: ReactNode }) {
    return (
        <div className={`dash-card${plegable ? ' dash-esq-plegable' : ''}`}>
            <div className="dash-esq-titulo"><Linea ancho={titulo} alto={27.6} letra={27.6} /></div>
            <div className="dash-esq-cuerpo">{children}</div>
        </div>
    );
}

/** Filas con el nombre a la izquierda y el dato o el botón a la derecha. `angosta`: su alto en una card angosta, con más renglones. */
const Filas = ({ n, alto, angosta = alto, boton }: { n: number; alto: number; angosta?: number; boton?: boolean }) => repetir(n, i => (
    <div key={i} className="dash-esq-fila" style={{ '--alto': `${alto}px`, '--angosta': `${angosta}px` } as CSSProperties}>
        <Linea ancho={['34%', '26%', '40%'][i % 3]} />
        {boton ? <span className="dash-hueso dash-esq-boton" /> : <Linea ancho="28%" />}
    </div>
));

const Indicador = ({ clase }: { clase: string }) => (
    <div className={clase}><Linea ancho="55%" /><Linea ancho={56} alto={38.7} letra={38.7} /><Linea ancho="75%" /></div>
);

/** Las cards usan las mismas grillas que la pestaña real: se acomodan igual en cada ancho. */
const PESTANAS = {
    mando: () => (
        <div className="dash-mando">
            <div className="dash-kpi-row">
                {['dash-kpi-ancho', '', '', 'dash-kpi-ancho dash-kpi-revisar'].map((ancho, i) => <Indicador key={i} clase={`dash-kpi-chip ${ancho}`} />)}
            </div>
            <div className="dash-main-grid">
                <div className="dash-left-col">
                    <div className="dash-card dash-cola-card">
                        <div className="dash-esq-titulo"><Linea ancho={170} alto={27.6} letra={27.6} /></div>
                        <div className="dash-esq-encabezado"><Linea ancho="45%" /></div>
                        {repetir(8, i => (
                            <div key={i} className="dash-esq-fila dash-esq-alerta">
                                <Linea ancho={60} /><Linea ancho={['24%', '18%', '30%'][i % 3]} alto={24} />
                                <span className="dash-hueso dash-esq-boton" />
                            </div>
                        ))}
                        <Linea ancho="35%" alto={33} />
                    </div>
                </div>
                <div className="dash-right-col">
                    <Card titulo={220}>
                        <Linea ancho="50%" /><Linea ancho="40%" alto={45} /><Linea ancho="30%" alto={24} /><Linea ancho="55%" alto={28} />
                        <Bloque alto={6} /><Linea ancho="42%" alto={53} />
                    </Card>
                    <Card titulo={150}>
                        <Bloque alto={200} /><Linea ancho="95%" alto={17} /><Linea ancho="90%" alto={17} /><Linea ancho="45%" alto={17} />
                        <Linea ancho="75%" alto={45} /><Linea ancho="30%" alto={32} />
                    </Card>
                </div>
            </div>
        </div>
    ),
    salud: () => (
        <>
            <div className="dash-salud-main-grid">
                <Card titulo={160}><Filas n={3} alto={45} angosta={62} boton /><Linea ancho="25%" alto={37} /></Card>
                <Card titulo={170}>
                    <Linea ancho="25%" alto={29} /><Filas n={3} alto={45} angosta={65} boton />
                    <div className="dash-salud-revisar-divider" />
                    <Linea ancho="30%" alto={29} /><Filas n={5} alto={40} angosta={86} />
                </Card>
                <Card titulo={230} plegable>
                    <Bloque alto={20} /><Linea ancho="85%" alto={37} /><Linea ancho="45%" alto={25} />
                    <Linea ancho="45%" alto={61} />
                    <div className="dash-esq-pila">{repetir(3, i => <Bloque key={i} alto={42} />)}</div>
                    <Linea ancho="65%" alto={53} />
                </Card>
            </div>
            <div className="dash-salud-kpi-row">
                {repetir(4, i => <Indicador key={i} clase="dash-salud-kpi dash-esq-kpi-salud" />)}
            </div>
            <div className="dash-salud-mid-grid">
                <Card titulo={150} plegable>
                    <Bloque alto={34} ancho={190} /><div className="dash-esq-grafico"><Bloque alto={150} /></div><Linea ancho="40%" alto={37} />
                </Card>
                <Card titulo={200} plegable><Filas n={4} alto={33} /><Linea ancho="80%" alto={53} /></Card>
            </div>
            <div className="dash-salud-bottom-grid">
                <Card titulo={110} plegable><Filas n={6} alto={38} /></Card>
                <Card titulo={170} plegable><Bloque alto={37} /><Linea ancho="50%" alto={45} /><Filas n={3} alto={37} /></Card>
                <Card titulo={150} plegable>
                    <Linea ancho="35%" /><Linea ancho="40%" alto={39} letra={39} /><Linea ancho="25%" alto={37} /><Bloque alto={20} /><Linea ancho="70%" alto={61} />
                </Card>
            </div>
        </>
    ),
    ejecutivo: () => (
        <>
            <div className="dash-exec-hero">
                <div className="dash-esq-titulo"><Linea ancho={190} alto={27.6} letra={27.6} /></div>
                <div className="vigia-table-wrapper dash-esq-tabla">
                    <div className="dash-esq-tabla-encabezado"><Linea ancho="85%" /></div>
                    {repetir(3, i => (
                        <div key={i} className="dash-esq-tabla-fila"><Linea ancho={140} alto={23} />{repetir(6, j => <Linea key={j} ancho={36} alto={23} />)}</div>
                    ))}
                </div>
            </div>
            <div className="dash-exec-bottom-grid">
                <Card titulo={270}><Bloque alto={130} /><Filas n={4} alto={26} /></Card>
                <Card titulo={210}>
                    <div className="dash-team-kpis">
                        {repetir(3, i => <div key={i}><Linea ancho="70%" alto={17} /><Linea ancho={52} alto={34} letra={34} /><Linea ancho="85%" alto={33} /></div>)}
                    </div>
                    <Linea ancho="45%" alto={37} /><Bloque alto={108} />
                </Card>
            </div>
        </>
    ),
};

/** Mientras carga una pestaña por primera vez: la forma de lo que va a aparecer, para que los datos no empujen todo al llegar. */
export default function DashboardEsqueleto({ pestana }: { pestana: keyof typeof PESTANAS }) {
    return (
        <div role="status">
            <span className="visually-hidden">Cargando…</span>
            {PESTANAS[pestana]()}
        </div>
    );
}
