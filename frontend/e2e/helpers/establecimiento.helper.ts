import { type Page } from '@playwright/test';

/**
 * Helper para manipular el selector de establecimiento del menú de VigIA.
 * En el celular abre primero el menú; en la tira de íconos el selector ya está a la vista.
 */

async function resolverSelectorEstablecimiento(page: Page) {
  const selector = page.locator('.sidebar-selector-nombre');
  const abrir = page.getByRole('button', { name: 'Abrir menú' });

  await selector.or(abrir).first().waitFor({ state: 'visible', timeout: 10000 });
  if (!(await selector.isVisible()) && (await abrir.isVisible())) await abrir.click();
  await selector.waitFor({ state: 'visible', timeout: 10000 });
  return selector;
}

/**
 * Selecciona un establecimiento por su nombre en el selector del menú.
 *
 * @example
 * await seleccionarEstablecimiento(page, 'Fixture A');
 */
export async function seleccionarEstablecimiento(page: Page, nombre: string): Promise<void> {
  const selector = await resolverSelectorEstablecimiento(page);
  await selector.click();
  await page.locator('.sidebar-lista').getByRole('button', { name: nombre, exact: true }).click();

  // Da un pequeño margen para que el estado global (Zustand) y las queries se actualicen
  await page.waitForTimeout(300);
}

/**
 * Obtiene el nombre del establecimiento actualmente seleccionado en el menú.
 */
export async function obtenerEstablecimientoSeleccionado(page: Page): Promise<string> {
  const selector = await resolverSelectorEstablecimiento(page);
  return (await selector.innerText()).trim();
}

/**
 * Obtiene la lista de nombres de todos los establecimientos disponibles en el selector.
 */
export async function obtenerEstablecimientosDisponibles(page: Page): Promise<string[]> {
  const selector = await resolverSelectorEstablecimiento(page);
  // Con uno solo no hay lista: se ve el nombre
  if (!(await page.locator('#establecimiento-selector').count())) return [(await selector.innerText()).trim()];
  await selector.click();
  const lista = page.locator('.sidebar-lista');
  await lista.waitFor({ state: 'visible' });
  const nombres = await lista.getByRole('button').allInnerTexts();
  await page.keyboard.press('Escape');
  return nombres.map((nombre) => nombre.trim());
}
