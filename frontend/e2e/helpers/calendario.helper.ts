import { expect, type APIRequestContext, type Page } from '@playwright/test';
import { idEstablecimiento, tokenPorClave } from './api.helper';

/**
 * Datos y pantalla del calendario compartido. Los eventos llevan títulos únicos y quedan en el escenario: ningún otro
 * spec los mira y se borran con su establecimiento en la próxima carga (ON DELETE CASCADE).
 */

export interface EventoApi {
  id: number;
  titulo: string;
  /** 'YYYY-MM-DD' */
  fecha: string;
  /** 'HH:mm'; null es todo el día. */
  hora: string | null;
  tipo: 'REPRODUCTIVO' | 'SANITARIO' | 'MANEJO';
  lugar: string | null;
  descripcion: string | null;
  version: number;
}

/** La fecha de hoy en el campo, que es la del mes con el que abre la página. */
export function hoyArgentina(): string {
  return new Date().toLocaleDateString('sv-SE', { timeZone: 'America/Argentina/Buenos_Aires' });
}

/** Evento creado por un usuario del escenario. Sin más datos es de hoy a las 08:00, de tipo Sanitario. */
export async function crearEventoApi(
  request: APIRequestContext,
  clave: string,
  establecimiento: string,
  datos: Partial<EventoApi> & { titulo: string }
): Promise<EventoApi> {
  const token = await tokenPorClave(request, clave);
  const id = await idEstablecimiento(request, token, establecimiento);
  const respuesta = await request.post(`/api/v1/establecimientos/${id}/eventos`, {
    headers: { Authorization: `Bearer ${token}` },
    data: { fecha: hoyArgentina(), hora: '08:00', tipo: 'SANITARIO', ...datos },
  });
  expect(respuesta.status(), await respuesta.text()).toBe(201);
  return respuesta.json();
}

/** Los eventos de un establecimiento entre dos fechas, como los ve ese usuario. */
export async function eventosApi(
  request: APIRequestContext,
  clave: string,
  establecimiento: string,
  desde = hoyArgentina(),
  hasta = desde
): Promise<EventoApi[]> {
  const token = await tokenPorClave(request, clave);
  const id = await idEstablecimiento(request, token, establecimiento);
  const respuesta = await request.get(`/api/v1/establecimientos/${id}/eventos`, {
    headers: { Authorization: `Bearer ${token}` },
    params: { desde, hasta },
  });
  expect(respuesta.status(), await respuesta.text()).toBe(200);
  return respuesta.json();
}

export const grilla = (page: Page) => page.getByRole('region', { name: /^Eventos de/ });

/** El evento en la grilla del mes. El nombre del botón es "08:00 Título , 29 de diciembre". */
export const eventoEnGrilla = (page: Page, titulo: string) =>
  grilla(page).getByRole('button', { name: new RegExp(`${titulo} ?, \\d`) });

/** Entra al calendario por el menú y espera los eventos del mes: recién ahí vale afirmar que uno no está. */
export async function irAlCalendario(page: Page): Promise<void> {
  await page.getByRole('link', { name: 'Calendario', exact: true }).click();
  await expect(grilla(page)).toHaveAttribute('aria-busy', 'false');
}

/** Abre el detalle de un evento desde la grilla. */
export async function abrirDetalle(page: Page, titulo: string) {
  await eventoEnGrilla(page, titulo).click();
  const detalle = page.getByRole('dialog', { name: titulo });
  await expect(detalle.getByRole('button', { name: 'Cerrar' })).toBeVisible();
  return detalle;
}

/**
 * El panel de alta o edición, ya abierto. Al terminar de entrar pone el foco en el título.
 */
export async function formularioAbierto(page: Page, nombre: 'Nuevo evento' | 'Editar evento') {
  const formulario = page.getByRole('dialog', { name: nombre });
  await expect(formulario.getByLabel('Título')).toBeFocused();
  return formulario;
}
