import { useEffect, useRef } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { conectarGoogle, tomarStateDeGoogle } from '../api/googleCalendarApi';
import { showAlert } from '../store/dialogStore';
import { mensajeDeError } from '../utils/errores';
import './CalendarioPage.css';

/** Google vuelve acá después de pedir el permiso, con un código que el servidor cambia por el acceso. */
export default function GoogleCalendarCallbackPage() {
  const [params] = useSearchParams();
  const navigate = useNavigate();
  const procesado = useRef(false);
  const enPantalla = useRef(false);

  useEffect(() => {
    enPantalla.current = true;
    return () => { enPantalla.current = false; };
  }, []);

  useEffect(() => {
    // El código sirve una sola vez, y StrictMode corre los efectos dos veces.
    if (procesado.current) return;
    procesado.current = true;

    const volver = (aviso?: string) => {
      // Si mientras tanto se fue a otra página, no lo trae de vuelta.
      if (enPantalla.current) navigate('/calendario', { replace: true, state: aviso ? { aviso } : null });
    };
    const fallo = (mensaje: string) => {
      void showAlert(mensaje, { title: 'Google Calendar', variant: 'error' });
      volver();
    };

    const code = params.get('code');
    const state = params.get('state');
    const error = params.get('error');
    const esperado = tomarStateDeGoogle();
    if (code && state && state === esperado) {
      // Saca el código de la barra y del historial.
      navigate('/calendario/google', { replace: true });
      conectarGoogle(code, state).then(
        () => volver('Google Calendar conectado.'),
        err => fallo(mensajeDeError(err, 'No se pudo conectar Google Calendar. Probá de nuevo.')));
    } else if (code) {
      fallo('No pudimos comprobar que esta conexión la empezaste vos en esta pestaña. Empezá de nuevo desde el calendario.');
    } else if (error && error !== 'access_denied') {
      fallo('Google no completó la conexión. Probá de nuevo.');
    } else {
      volver();
    }
  }, [params, navigate]);

  return (
    <div className="vigia-page-container cal-page">
      <p role="status" className="cal-contenido">Conectando con Google Calendar…</p>
    </div>
  );
}
