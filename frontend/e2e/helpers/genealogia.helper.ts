import { expect, type APIRequestContext } from '@playwright/test';
import type { ContextoRodeo } from './rodeo.helper';

/**
 * Registros externos (toros de IA y ancestros que no están en el campo) por API, para armar pedigríes en los specs de
 * genealogía. El nombre lo pone el test, con un sufijo único: los navegadores corren en paralelo sobre "Fixture A".
 */
export async function crearExterno(
  request: APIRequestContext,
  ctx: ContextoRodeo,
  datos: { nombre: string; codigoNaab?: string; sexo?: 'HEMBRA' | 'MACHO'; padreId?: number; disponibleServicio?: boolean }
): Promise<number> {
  const respuesta = await request.post(`/api/v1/establecimientos/${ctx.establecimientoId}/externos`, {
    headers: { Authorization: `Bearer ${ctx.tokenProductor}` },
    data: {
      nombre: datos.nombre,
      codigoNaab: datos.codigoNaab ?? null,
      registro: null,
      sexo: datos.sexo ?? 'MACHO',
      raza: 'Holando',
      fechaNacimiento: null,
      madreId: null,
      padreId: datos.padreId ?? null,
      disponibleServicio: datos.disponibleServicio ?? false,
    },
  });
  expect(respuesta.status(), await respuesta.text()).toBe(201);
  return (await respuesta.json()).id as number;
}
