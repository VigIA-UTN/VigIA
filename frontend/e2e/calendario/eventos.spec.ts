import { test, expect, type Page } from '@playwright/test';
import {
  crearEventoApi,
  eventoEnGrilla,
  eventosApi,
  formularioAbierto,
  grilla,
  hoyArgentina,
  irAlCalendario,
  login,
  loginPorClave,
  productorDeEstablecimientoVacio,
  sufijoUnico,
} from '../helpers';

/** Calendario: alta de eventos, filtros, próximos y cambio de año, contra el backend real. */

interface DatosFormulario {
  titulo: string;
  fecha?: string;
  hora?: string;
  tipo: string;
  lugar?: string;
}

/** Alta por el formulario. Lo que no se indica queda como lo propone la página: hoy, a las 08:00. */
async function crearPorFormulario(page: Page, { titulo, fecha, hora, tipo, lugar }: DatosFormulario) {
  await page.getByRole('button', { name: 'Nuevo evento' }).click();
  const formulario = await formularioAbierto(page, 'Nuevo evento');
  await formulario.getByLabel('Título').fill(titulo);
  if (fecha !== undefined) await formulario.getByLabel('Fecha').fill(fecha);
  if (hora === '') {
    // Como lo haría una persona: borrar solo la parte de la hora deja "--:00", que por sí solo frena el envío.
    await formulario.getByLabel('Hora', { exact: true }).press('Backspace');
    await formulario.getByLabel('Todo el día').check();
  } else if (hora !== undefined) {
    await formulario.getByLabel('Hora', { exact: true }).fill(hora);
  }
  await formulario.getByLabel('Tipo').selectOption({ label: tipo });
  if (lugar !== undefined) await formulario.getByLabel('Lugar (opcional)').fill(lugar);
  await formulario.getByRole('button', { name: 'Crear y compartir' }).click();
  await expect(formulario).toHaveCount(0);
}

/** La celda de un día de la grilla, por su botón ("Crear evento el 31 de diciembre"). */
const celda = (page: Page, dia: string) =>
  page.locator('.cal-dia').filter({ has: page.getByRole('button', { name: `Crear evento el ${dia}`, exact: true }) });

test.describe('Calendario - Eventos (UI)', () => {
  test('Un evento sin hora es de todo el día', async ({ page, request }) => {
    const titulo = `Todo el día ${sufijoUnico()}`;
    await loginPorClave(page, 'productorA');
    await irAlCalendario(page);

    await crearPorFormulario(page, { titulo, hora: '', tipo: 'Manejo', lugar: 'Manga' });
    await expect(page.getByText('Evento compartido con el establecimiento.')).toBeVisible();

    // En la grilla va sin hora; en el detalle lo dice.
    await expect(eventoEnGrilla(page, titulo)).toHaveText(new RegExp(`^${titulo}`));
    await eventoEnGrilla(page, titulo).click();
    const detalle = page.getByRole('dialog', { name: titulo });
    await expect(detalle.getByText(/· Todo el día$/)).toBeVisible();
    await expect(detalle.getByText('Manga')).toBeVisible();

    const guardado = (await eventosApi(request, 'productorA', 'Fixture A')).find((e) => e.titulo === titulo);
    expect(guardado).toMatchObject({ fecha: hoyArgentina(), hora: null, tipo: 'MANEJO', lugar: 'Manga' });
  });

  test('Sin título, fecha o tipo avisa y no guarda', async ({ page, request }) => {
    const titulo = `Incompleto ${sufijoUnico()}`;
    await loginPorClave(page, 'productorA');
    await irAlCalendario(page);
    let altas = 0;
    page.on('request', (r) => {
      if (r.method() === 'POST' && r.url().endsWith('/eventos')) altas++;
    });

    await page.getByRole('button', { name: 'Nuevo evento' }).click();
    const formulario = await formularioAbierto(page, 'Nuevo evento');
    const enviar = formulario.getByRole('button', { name: 'Crear y compartir' });
    const aviso = formulario.getByRole('alert');

    // Falta todo menos la fecha, que viene con la de hoy.
    await enviar.click();
    await expect(aviso).toHaveText('Completá el título, la fecha y el tipo.');
    // Falta el tipo.
    await formulario.getByLabel('Título').fill(titulo);
    await enviar.click();
    await expect(aviso).toBeVisible();
    // Falta la fecha.
    await formulario.getByLabel('Tipo').selectOption({ label: 'Sanitario' });
    await formulario.getByLabel('Fecha').fill('');
    await enviar.click();
    await expect(aviso).toBeVisible();
    expect(altas).toBe(0);

    // Con todo, se guarda.
    await formulario.getByLabel('Fecha').fill(hoyArgentina());
    await enviar.click();
    await expect(eventoEnGrilla(page, titulo)).toBeVisible();
    expect(altas).toBe(1);
    expect((await eventosApi(request, 'productorA', 'Fixture A')).filter((e) => e.titulo === titulo)).toHaveLength(1);
  });

  test('Los filtros esconden y vuelven a mostrar los eventos de su tipo', async ({ page, request }) => {
    const sufijo = sufijoUnico();
    const [sanitario, manejo] = [`Vacunación ${sufijo}`, `Recorrida ${sufijo}`];
    await crearEventoApi(request, 'productorA', 'Fixture A', { titulo: sanitario, tipo: 'SANITARIO' });
    await crearEventoApi(request, 'productorA', 'Fixture A', { titulo: manejo, tipo: 'MANEJO' });
    await loginPorClave(page, 'productorA');
    await irAlCalendario(page);
    await expect(eventoEnGrilla(page, sanitario)).toBeVisible();
    await expect(eventoEnGrilla(page, manejo)).toBeVisible();

    const filtro = page.getByRole('group', { name: 'Filtrar por tipo' }).getByRole('button', { name: 'Sanitario' });
    await filtro.click();
    await expect(filtro).toHaveAttribute('aria-pressed', 'false');
    await expect(eventoEnGrilla(page, sanitario)).toHaveCount(0);
    await expect(eventoEnGrilla(page, manejo)).toBeVisible();

    await filtro.click();
    await expect(filtro).toHaveAttribute('aria-pressed', 'true');
    await expect(eventoEnGrilla(page, sanitario)).toBeVisible();
  });

  test('Próximos eventos muestra los 4 que siguen, en orden, y no los pasados', async ({ page, request }) => {
    // Establecimiento propio: en Fixture A los eventos de los otros tests ocuparían los 4 lugares.
    const usuario = await productorDeEstablecimientoVacio(request);
    await login(page, usuario.email, usuario.password);
    await irAlCalendario(page);
    const proximos = page.getByRole('region', { name: 'Próximos eventos' });
    await expect(proximos.getByText('No hay eventos próximos.')).toBeVisible();
    await expect(page.getByText('No hay eventos en este mes.')).toBeVisible();

    const enDias = (n: number) => {
      const fecha = new Date(`${hoyArgentina()}T00:00:00Z`);
      fecha.setUTCDate(fecha.getUTCDate() + n);
      return fecha.toISOString().slice(0, 10);
    };
    await crearPorFormulario(page, { titulo: 'Quinto', fecha: enDias(300), tipo: 'Manejo' });
    await crearPorFormulario(page, { titulo: 'Cuarto', fecha: enDias(40), tipo: 'Reproductivo' });
    await crearPorFormulario(page, { titulo: 'Segundo', fecha: enDias(1), hora: '07:30', tipo: 'Sanitario', lugar: 'Potrero 3' });
    await crearPorFormulario(page, { titulo: 'Tercero', fecha: enDias(1), hora: '18:00', tipo: 'Sanitario' });
    await crearPorFormulario(page, { titulo: 'Primero', fecha: enDias(1), hora: '', tipo: 'Manejo' });
    await crearPorFormulario(page, { titulo: 'Pasado', fecha: enDias(-1), tipo: 'Manejo' });

    await expect(proximos.getByRole('button').locator('strong')).toHaveText(['Primero', 'Segundo', 'Tercero', 'Cuarto']);
    await expect(proximos.getByRole('button', { name: /Segundo/ })).toContainText('Potrero 3');

    await proximos.getByRole('button', { name: /Segundo/ }).click();
    await expect(page.getByRole('dialog', { name: 'Segundo' }).getByText(/· 07:30$/)).toBeVisible();
  });

  test('Sin configurar Google, la página funciona y no ofrece conectarlo', async ({ page, request }) => {
    const titulo = `Sin Google ${sufijoUnico()}`;
    await crearEventoApi(request, 'productorA', 'Fixture A', { titulo });
    await loginPorClave(page, 'productorA');
    const estado = page.waitForResponse((r) => /\/api\/v1\/google-calendar$/.test(r.url()) && r.request().method() === 'GET');
    await irAlCalendario(page);

    expect(await (await estado).json(), 'los E2E corren sin las variables GOOGLE_CALENDAR_*, como en infra/.env.example')
      .toMatchObject({ estado: 'NO_DISPONIBLE' });
    await expect(eventoEnGrilla(page, titulo)).toBeVisible();
    await expect(page.getByRole('region', { name: 'Próximos eventos' })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Google Calendar' })).toHaveCount(0);
    await expect(page.getByRole('alert')).toHaveCount(0);
  });
});

for (const zona of ['America/Argentina/Buenos_Aires', 'UTC']) {
  test.describe(`Calendario - De diciembre a enero, con el navegador en ${zona}`, () => {
    test.use({ timezoneId: zona });

    test('Los eventos del 31/12 y del 01/01 quedan en su día', async ({ page, request }) => {
      const sufijo = sufijoUnico();
      const [fin, inicio] = [`Fin de año ${sufijo}`, `Año nuevo ${sufijo}`];
      // 31/12/2026 a las 23:30 en Argentina: en UTC ya es 2027.
      await page.clock.setFixedTime(new Date('2027-01-01T02:30:00Z'));
      await loginPorClave(page, 'productorA');
      await irAlCalendario(page);

      const mes = (nombre: string) => page.getByRole('heading', { name: nombre, exact: true });
      const numero = (dia: string) => page.getByRole('button', { name: `Crear evento el ${dia}`, exact: true });
      await expect(mes('Diciembre 2026')).toBeVisible();
      await expect(numero('31 de diciembre')).toHaveAttribute('aria-current', 'date');

      // El 31 se crea a última hora y con la fecha que propone la página; el 1, a primera hora y desde su día.
      await crearPorFormulario(page, { titulo: fin, hora: '23:59', tipo: 'Manejo' });
      await expect(celda(page, '31 de diciembre').getByRole('button', { name: fin })).toBeVisible();

      await page.getByRole('button', { name: 'Mes siguiente' }).click();
      await expect(mes('Enero 2027')).toBeVisible();
      await numero('1 de enero').click();
      const formulario = await formularioAbierto(page, 'Nuevo evento');
      await expect(formulario.getByLabel('Fecha')).toHaveValue('2027-01-01');
      await formulario.getByLabel('Título').fill(inicio);
      await formulario.getByLabel('Hora', { exact: true }).fill('00:00');
      await formulario.getByLabel('Tipo').selectOption({ label: 'Manejo' });
      await formulario.getByRole('button', { name: 'Crear y compartir' }).click();
      await expect(formulario).toHaveCount(0);

      // La semana del cambio de año está en los dos meses: en ambos, cada evento en su día y una sola vez.
      const enSuDia = async () => {
        await expect(celda(page, '31 de diciembre').getByRole('button', { name: `23:59 ${fin}` })).toBeVisible();
        await expect(celda(page, '1 de enero').getByRole('button', { name: `00:00 ${inicio}` })).toBeVisible();
        await expect(grilla(page).getByRole('button', { name: sufijo })).toHaveCount(2);
      };
      await expect(mes('Enero 2027')).toBeVisible();
      await enSuDia();
      await page.getByRole('button', { name: 'Mes anterior' }).click();
      await expect(mes('Diciembre 2026')).toBeVisible();
      await enSuDia();
      await page.getByRole('button', { name: 'Mes anterior' }).click();
      await expect(mes('Noviembre 2026')).toBeVisible();
      await expect(grilla(page)).toHaveAttribute('aria-busy', 'false');
      await expect(grilla(page).getByRole('button', { name: sufijo })).toHaveCount(0);
      await page.getByRole('button', { name: 'Hoy', exact: true }).click();
      await expect(mes('Diciembre 2026')).toBeVisible();

      const guardados = (await eventosApi(request, 'productorA', 'Fixture A', '2026-12-31', '2027-01-01'))
        .filter((e) => e.titulo.endsWith(sufijo));
      expect(guardados.map((e) => [e.titulo, e.fecha, e.hora]))
        .toEqual([[fin, '2026-12-31', '23:59'], [inicio, '2027-01-01', '00:00']]);
    });
  });
}
