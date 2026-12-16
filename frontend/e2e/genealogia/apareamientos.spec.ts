import { test, expect, type Page } from '@playwright/test';
import { loginPorRol, contextoRodeo, crearAnimal, crearExterno, sufijoUnico, ESTABLECIMIENTO_E2 } from '../helpers';

/**
 * Apareamientos: registrar un toro de IA en "Toros externos", rankear los toros para una vaca y sacar un toro del
 * ranking al apagar "disponible".
 *
 * El pedigrí de cada test: la vaca es hija de un toro externo S; el toro que se registra por la UI también, así que son
 * medio hermanos y la cría tendría F = 12,5 % (Evitar). Otro toro sin padres cargados queda Apto con la advertencia de
 * pedigrí incompleto. Todo con nombres únicos: los navegadores corren en paralelo sobre "Fixture A".
 */

const tablaRanking = (page: Page) => page.getByRole('table', { name: 'Toros candidatos', exact: true });
const tablaToros = (page: Page) => page.getByRole('table', { name: 'Toros externos' });

test.describe('Genealogía - Apareamientos', () => {
  test('Registrar un toro de IA, verlo en el ranking con su veredicto y sacarlo al apagar "disponible"', async ({
    page,
    request,
  }) => {
    const ctx = await contextoRodeo(request);
    const sufijo = sufijoUnico();
    const abuelo = `Abuelo ${sufijo}`;
    const abueloId = await crearExterno(request, ctx, { nombre: abuelo });
    const sinPedigri = `Sin pedigri ${sufijo}`;
    await crearExterno(request, ctx, { nombre: sinPedigri, disponibleServicio: true });
    const vaca = await crearAnimal(request, ctx, { fechaNacimiento: '2021-04-01', padreId: abueloId });
    const toro = `Toro nuevo ${sufijo}`;

    await loginPorRol(page, 'PRODUCTOR', { establecimiento: ESTABLECIMIENTO_E2 });
    await expect(page).toHaveURL(/\/dashboard/);
    await page.goto('/apareamientos?tab=toros');

    // Alta del toro por la UI, hijo del mismo abuelo que la vaca y con semen disponible.
    await page.getByRole('button', { name: 'Registrar toro' }).click();
    const modal = page.getByRole('dialog', { name: 'Registrar externo' });
    await modal.getByLabel('Nombre*').fill(toro);
    await modal.getByLabel('Código NAAB').fill(`29HO${sufijo}`);
    const padre = modal.getByLabel('Padre', { exact: true });
    const opcionAbuelo = padre.locator('option', { hasText: abuelo });
    await expect(opcionAbuelo).toHaveCount(1, { timeout: 10000 });
    await padre.selectOption((await opcionAbuelo.getAttribute('value'))!);
    await modal.getByLabel('Disponible para servicio (hay semen)').check();
    await modal.getByRole('button', { name: 'Guardar' }).click();
    await expect(modal).toHaveCount(0, { timeout: 10000 });
    await expect(tablaToros(page).getByRole('row', { name: new RegExp(toro) })).toContainText(abuelo);

    // Ranking de la vaca: el medio hermano es Evitar; el toro sin padres, Apto con la advertencia.
    await page.getByRole('tab', { name: 'Ranking' }).click();
    const vacaSelect = page.getByLabel('Vaca', { exact: true });
    const opcionVaca = vacaSelect.locator('option', { hasText: vaca.idCaravanaOficial });
    await expect(opcionVaca).toHaveCount(1, { timeout: 10000 });
    await vacaSelect.selectOption((await opcionVaca.getAttribute('value'))!);

    const filaToro = tablaRanking(page).getByRole('row', { name: new RegExp(toro) });
    await expect(filaToro).toContainText('Evitar', { timeout: 15000 });
    await expect(filaToro).toContainText('12,5 %');
    const filaSinPedigri = tablaRanking(page).getByRole('row', { name: new RegExp(sinPedigri) });
    await expect(filaSinPedigri).toContainText('Apto');
    await expect(filaSinPedigri).toContainText('Pedigrí incompleto');

    // El detalle muestra al abuelo como ancestro en común.
    await filaToro.getByRole('button', { name: new RegExp(toro) }).click();
    const detalle = page.getByRole('region', { name: 'Detalle del apareamiento' });
    await expect(detalle.getByRole('heading', { name: new RegExp(toro) })).toBeVisible({ timeout: 10000 });
    await expect(detalle.locator('.apa-ancestros')).toContainText(abuelo);
    await expect(detalle.locator('.apa-ancestros')).toContainText('1 gen. de la vaca · 1 del toro');

    // Sin semen disponible, sale del ranking.
    await page.getByRole('tab', { name: 'Toros externos' }).click();
    // El switch cambia al clic y vuelve atrás si la API falla: click() y esperar que quede apagado.
    const disponible = page.getByLabel(`Disponible para servicio: ${toro}`);
    await disponible.click();
    await expect(disponible).not.toBeChecked({ timeout: 10000 });
    await page.getByRole('tab', { name: 'Ranking' }).click();
    await expect(tablaRanking(page).getByRole('row', { name: new RegExp(sinPedigri) })).toBeVisible({
      timeout: 15000,
    });
    await expect(tablaRanking(page).getByRole('row', { name: new RegExp(toro) })).toHaveCount(0);
  });
});
