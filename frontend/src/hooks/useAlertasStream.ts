import { useEffect, useRef, useState } from 'react';
import type { AlertaResponse } from '../api/alertaApi';
import { suscribirAlertas } from '../api/alertaStream';
import { useAuthStore } from '../store/authStore';

/** El servidor cierra y reabre la conexión cada tanto: recién con un corte más largo que esto se avisa. */
const ESPERA_CORTE_MS = 10_000;
const REINTENTO_MS = 60_000;

/**
 * Escucha las alertas en tiempo real del establecimiento sobre la conexión SSE compartida
 * (ver alertaStream.ts). Los callbacks se leen siempre en su última versión, así cambiar filtros
 * u otro estado del componente no reabre la conexión. Devuelve true mientras la conexión está cortada.
 */
export function useAlertasStream(
  establecimientoId: number | null | undefined,
  onAlerta: (alerta: AlertaResponse) => void,
  onReconectado?: () => void,
  habilitado: boolean = true,
): boolean {
  const token = useAuthStore((s) => s.token);
  const onAlertaRef = useRef(onAlerta);
  const onReconectadoRef = useRef(onReconectado);

  useEffect(() => {
    onAlertaRef.current = onAlerta;
    onReconectadoRef.current = onReconectado;
  });

  const [cortada, setCortada] = useState(false);
  const huboCorte = useRef(false);
  const [intento, setIntento] = useState(0);

  useEffect(() => {
    if (!establecimientoId || !habilitado) return;
    let espera: ReturnType<typeof setTimeout> | undefined;
    const baja = suscribirAlertas(establecimientoId, token, {
      onAlerta: (alerta) => onAlertaRef.current(alerta),
      onEstado: (enVivo) => {
        if (!enVivo) {
          huboCorte.current = true;
          espera ??= setTimeout(() => setCortada(true), ESPERA_CORTE_MS);
          return;
        }
        clearTimeout(espera);
        espera = undefined;
        setCortada(false);
        // El replay del backend solo trae alertas nuevas, no cambios: al volver hay que pedir los datos.
        if (huboCorte.current) onReconectadoRef.current?.();
        huboCorte.current = false;
      },
    });
    return () => {
      clearTimeout(espera);
      baja();
    };
  }, [establecimientoId, token, habilitado, intento]);

  // Si el servidor contestó con error, EventSource no vuelve a probar: volver a suscribirse abre otra conexión.
  useEffect(() => {
    if (!cortada) return;
    const reintento = setInterval(() => setIntento((n) => n + 1), REINTENTO_MS);
    return () => clearInterval(reintento);
  }, [cortada]);

  return cortada;
}
