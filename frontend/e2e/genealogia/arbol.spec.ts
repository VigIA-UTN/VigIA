import { test, expect, type Page } from '@playwright/test';
import {
  loginPorRol, contextoRodeo, crearAnimal, crearExterno, pestanaAnimal, sufijoUnico, ESTABLECIMIENTO_E2,
} from '../helpers';

/**
 * Genealogía: progenitores desde la pestaña del animal, el árbol, y lo que un toro no tiene (fase 1: sin
 * reproducción ni celo).
 *
 * Precondiciones: productorA con "Fixture A". Cada test crea por API sus animales y externos con nombres únicos.
 */

async function entrar(page: Page) {
  await loginPorRol(page, 'PRODUCTOR', { establecimiento: ESTABLECIMIENTO_E2 });
  await expect(page).toHaveURL(/\/dashboard/);
}

/** Elige en un select la opción que contiene el texto (las opciones llevan "ID · alias" o "Nombre (NAAB)"). */
async function elegir(page: Page, etiqueta: string, texto: string) {
  const select = page.getByRole('dialog').getByLabel(etiqueta, { exact: true });
  const opcion = select.locator('option', { hasText: texto });
  await expect(opcion).toHaveCount(1, { timeout: 10000 });
  await select.selectOption((await opcion.getAttribute('value'))!);
}

test.describe('Genealogía - Árbol del animal', () => {
  test('Cargar madre y padre desde "Editar progenitores" y navegar el árbol', async ({ page, request }) => {
    const ctx = await contextoRodeo(request);
    const sufijo = sufijoUnico();
    const madre = await crearAnimal(request, ctx, { alias: `Madre ${sufijo}`, fechaNacimiento: '2019-03-01' });
    const toro = `Toro IA ${sufijo}`;
    await crearExterno(request, ctx, { nombre: toro, codigoNaab: `7HO${sufijo}` });
    const cria = await crearAnimal(request, ctx, { alias: `Cria ${sufijo}`, fechaNacimiento: '2024-05-01' });

    await entrar(page);
    await page.goto(`/animales/${cria.id}?tab=genealogia`);
    await expect(pestanaAnimal(page, 'Genealogía')).toHaveClass(/active/);
    const arbol = page.getByRole('region', { name: 'Árbol genealógico' });
    await expect(arbol.getByText('Desconocida')).toBeVisible({ timeout: 15000 });

    await page.getByRole('button', { name: 'Editar progenitores' }).click();
    await expect(page.getByRole('dialog')).toBeVisible();
    await elegir(page, 'Madre', madre.idCaravanaOficial);
    await elegir(page, 'Padre', toro);
    await page.getByRole('dialog').getByRole('button', { name: 'Guardar' }).click();
    await expect(page.getByRole('dialog')).toHaveCount(0, { timeout: 10000 });

    // La madre es del campo (un link a su árbol); el toro es externo.
    const cajaMadre = arbol.getByRole('link', { name: new RegExp(madre.idCaravanaOficial) });
    await expect(cajaMadre).toBeVisible({ timeout: 10000 });
    await expect(arbol.locator('.gt-caja-externa', { hasText: toro })).toContainText('Externo');

    // Desde la madre, la cría figura en su descendencia.
    await cajaMadre.click();
    await expect(page).toHaveURL(new RegExp(`/animales/${madre.id}\\?tab=genealogia`));
    await expect(page.getByRole('list', { name: 'Descendencia' })).toContainText(cria.idCaravanaOficial, {
      timeout: 15000,
    });
  });

  test('Un toro no tiene pestaña Reproducción ni aparece en Celo', async ({ page, request }) => {
    const ctx = await contextoRodeo(request);
    const toro = await crearAnimal(request, ctx, { sexo: 'MACHO', fechaNacimiento: '2022-01-01' });

    await entrar(page);
    // Aun con el deep link a Reproducción, cae en la pestaña por defecto.
    await page.goto(`/animales/${toro.id}?tab=reproduccion`);
    await expect(pestanaAnimal(page, 'Genealogía')).toBeVisible({ timeout: 15000 });
    await expect(pestanaAnimal(page, 'Reproducción')).toHaveCount(0);
    await pestanaAnimal(page, 'Genealogía').click();
    await expect(page.getByRole('heading', { name: 'Árbol genealógico' })).toBeVisible();
    await expect(page.getByRole('link', { name: 'Evaluar apareamiento' })).toHaveCount(0);

    await page.goto('/animales');
    const filas = page.locator('.vigia-table tbody tr.animal-row');
    await expect(filas.first()).toBeVisible({ timeout: 15000 });
    await page.getByPlaceholder(/Buscar por identificador/i).fill(toro.idCaravanaOficial);
    await expect(filas).toHaveCount(1, { timeout: 10000 });
    await page.getByRole('button', { name: 'Celo', exact: true }).click();
    await expect(filas).toHaveCount(0, { timeout: 10000 });
  });
});
