import { useEffect, useRef, useState, type ReactNode } from 'react';
import { Modal } from 'react-bootstrap';
import {
  cambiarOpcionesGoogle, desconectarGoogle, irAGoogle, pedirAutorizacionGoogle,
  type EstadoGoogle, type OpcionesGoogle,
} from '../api/googleCalendarApi';
import { showAlert, showConfirm } from '../store/dialogStore';
import { mensajeDeError } from '../utils/errores';
import GoogleIcon from './GoogleIcon';

interface Props {
  /** null si no se pudo consultar. */
  google: EstadoGoogle | null;
  /** Falló la carga de los eventos personales. */
  sinEventos: boolean;
  onCambio: (google: EstadoGoogle) => void;
  onAviso: (aviso: string) => void;
  onReintentar: () => void;
}

/** La conexión de cada usuario con su Google Calendar. Los estilos están en CalendarioPage.css. */
export default function GoogleCalendarCard({ google, sinEventos, onCambio, onAviso, onReintentar }: Props) {
  const [dialogo, setDialogo] = useState(false);
  // Lo que se está guardando; null si no hay nada en curso. Al fallar se descarta y vuelve a verse lo que hay en `google`.
  const [enCurso, setEnCurso] = useState<Partial<OpcionesGoogle> | null>(null);
  const [error, setError] = useState<string | null>(null);

  const tituloRef = useRef<HTMLHeadingElement>(null);
  const ultimoControl = useRef<HTMLElement | null>(null);

  // Un control deshabilitado o que ya no está pierde el foco: al terminar vuelve a él, o al título de la tarjeta.
  useEffect(() => {
    const control = ultimoControl.current;
    if (enCurso || !control) return;
    if (document.activeElement === document.body) (control.isConnected ? control : tituloRef.current)?.focus();
    ultimoControl.current = null;
  }, [enCurso]);

  if (google?.estado === 'NO_DISPONIBLE') return null;

  const ejecutar = async (cambio: Partial<OpcionesGoogle>, siFalla: string, accion: () => Promise<void>) => {
    setEnCurso(cambio);
    setError(null);
    try {
      await accion();
    } catch (err) {
      setError(mensajeDeError(err, siFalla));
    } finally {
      setEnCurso(null);
    }
  };

  const conectar = () => ejecutar({}, 'No se pudo abrir Google. Probá de nuevo.',
    async () => irAGoogle(await pedirAutorizacionGoogle()));

  const cambiar = (cambio: Partial<OpcionesGoogle>, control: HTMLElement) => {
    ultimoControl.current = control;
    return ejecutar(cambio, 'No se pudo guardar el cambio. Probá de nuevo.', async () => {
      const { autorizacionUrl, ...estado } = await cambiarOpcionesGoogle(cambio);
      onCambio(estado);
      if (autorizacionUrl && await showConfirm('Google te va a pedir un permiso más, para leer tus eventos.',
        { title: 'Ver mis eventos de Google', confirmText: 'Continuar', cancelText: 'Ahora no', variant: 'info' })) {
        irAGoogle(autorizacionUrl);
      }
    });
  };

  const desconectar = async (control: HTMLElement) => {
    const seguro = await showConfirm(
      'Se eliminan de tu cuenta de Google los calendarios que creó VigIA. Los eventos de VigIA siguen en VigIA.',
      { title: 'Desconectar Google Calendar', confirmText: 'Desconectar', danger: true });
    if (!seguro) return;
    ultimoControl.current = control;
    await ejecutar({}, 'No se pudo desconectar. Probá de nuevo.', async () => {
      const eliminados = await desconectarGoogle();
      onCambio({ estado: 'DESCONECTADO', email: null, envioActivo: false, lecturaActiva: false });
      if (eliminados) onAviso('Google Calendar desconectado.');
      else {
        await showAlert('Google Calendar quedó desconectado, pero puede haber quedado un calendario "VigIA" en tu cuenta '
          + 'de Google. Si lo ves, lo podés eliminar desde ahí.', { title: 'Google Calendar desconectado', variant: 'warning' });
      }
    });
  };

  const abrirDialogo = () => { setError(null); setDialogo(true); };
  const cerrarDialogo = () => { if (!enCurso) { setError(null); setDialogo(false); } };

  const opcion = (campo: keyof OpcionesGoogle, texto: string) => (
    <label className="cal-google-opcion">
      <input type="checkbox" checked={enCurso?.[campo] ?? google?.[campo] ?? false} disabled={!!enCurso}
        onChange={e => cambiar({ [campo]: e.target.checked }, e.target)} />
      {texto}
    </label>
  );
  const botonDesconectar = (
    <button type="button" className="cal-link cal-google-desconectar" disabled={!!enCurso}
      onClick={e => desconectar(e.currentTarget)}>Desconectar</button>
  );
  const alerta = error && <p role="alert" className="cal-google-error">{error}</p>;

  let contenido: ReactNode;
  if (!google) {
    contenido = (
      <p>No se pudo consultar la conexión. <button type="button" className="cal-link" onClick={onReintentar}>Reintentar</button></p>
    );
  } else if (google.estado === 'CONECTADO') {
    contenido = (
      <>
        <p>CONECTADO · {google.email}</p>
        {opcion('envioActivo', 'Enviar los eventos del establecimiento a Google')}
        {opcion('lecturaActiva', 'Ver mis eventos de Google acá (solo vos)')}
        {sinEventos && (
          <p role="status">
            No se pudieron cargar tus eventos de Google.{' '}
            <button type="button" className="cal-link" onClick={onReintentar}>Reintentar</button>
          </p>
        )}
        {botonDesconectar}
      </>
    );
  } else if (google.estado === 'RECONECTAR') {
    contenido = (
      <>
        <p>CONEXIÓN VENCIDA{google.email && ` · ${google.email}`}</p>
        <p>Volvé a conectar tu cuenta para seguir recibiendo los eventos del establecimiento.</p>
        <button type="button" className="cal-btn-google" disabled={!!enCurso} onClick={abrirDialogo}>
          <GoogleIcon />Volver a conectar
        </button>
        {botonDesconectar}
      </>
    );
  } else {
    contenido = (
      <>
        <p>Recibí los eventos del establecimiento en tu calendario personal.</p>
        <button type="button" className="cal-btn-google" onClick={abrirDialogo}><GoogleIcon />Conectar</button>
      </>
    );
  }

  return (
    <section className="cal-google" aria-labelledby="cal-google-titulo">
      <h2 id="cal-google-titulo" ref={tituloRef} tabIndex={-1}>Google Calendar</h2>
      {contenido}
      {!dialogo && alerta}

      <Modal show={dialogo} onHide={cerrarDialogo} centered className="cal-detalle cal-google-dialogo"
        backdropClassName="cal-detalle-fondo" aria-labelledby="cal-google-dialogo-titulo">
        <h2 id="cal-google-dialogo-titulo">Conectar Google Calendar</h2>
        <p>Vas a ir a Google para elegir tu cuenta y autorizar el acceso.</p>
        <ul>
          <li>Los eventos del establecimiento se copian a tu calendario.</li>
          <li>Tus eventos personales los ves solo vos.</li>
          <li>Podés desconectarlo cuando quieras.</li>
        </ul>
        {alerta}
        <button type="button" className="cal-btn-google" disabled={!!enCurso} onClick={conectar}>
          <GoogleIcon />Continuar con Google
        </button>
        <button type="button" className="cal-link cal-google-ahora-no" disabled={!!enCurso} onClick={cerrarDialogo}>Ahora no</button>
      </Modal>
    </section>
  );
}
