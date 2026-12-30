import { test as base, expect, type BrowserContext, type Page } from '@playwright/test';
import {
  abrirDetalle,
  crearEmpleado,
  crearEventoApi,
  eventoEnGrilla,
  eventosApi,
  formularioAbierto,
  hoyArgentina,
  idEstablecimiento,
  irAlCalendario,
  login,
  loginPorClave,
  seleccionarEstablecimiento,
  sql,
  sufijoUnico,
  tokenApi,
  tokenPorClave,
} from '../helpers';

/** Calendario: quién ve, edita y borra los eventos de un establecimiento, con varias personas a la vez. */

const test = base.extend<{ enCalendario: (clave: string) => Promise<Page> }>({
  /** Una persona del escenario con su propia sesión, ya en el calendario. */
  enCalendario: async ({ browser }, usar) => {
    const sesiones: BrowserContext[] = [];
    await usar(async (clave) => {
      const sesion = await browser.newContext();
      sesiones.push(sesion);
      const page = await sesion.newPage();
      await loginPorClave(page, clave);
      await irAlCalendario(page);
      return page;
    });
    for (const sesion of sesiones) await sesion.close();
  },
});

// Cada test inicia hasta cuatro sesiones: más tiempo que el default de 30 s.
test.describe.configure({ timeout: 90_000 });

test.describe('Calendario - Miembros del establecimiento (UI)', () => {
  test('Lo que crea el productor lo ven los demás miembros, y no otro establecimiento', async ({ request, enCalendario }) => {
    const titulo = `Vacunación ${sufijoUnico()}`;
    const productorA = await enCalendario('productorA');
    await productorA.getByRole('button', { name: 'Nuevo evento' }).click();
    const formulario = await formularioAbierto(productorA, 'Nuevo evento');
    await formulario.getByLabel('Título').fill(titulo);
    await formulario.getByLabel('Tipo').selectOption({ label: 'Sanitario' });
    await formulario.getByRole('button', { name: 'Crear y compartir' }).click();
    await expect(eventoEnGrilla(productorA, titulo)).toBeVisible();

    for (const clave of ['camperoA', 'veterinarioA']) {
      await expect(eventoEnGrilla(await enCalendario(clave), titulo), clave).toBeVisible();
    }

    // El evento propio de Fixture B muestra que su calendario cargó.
    const deB = `De Fixture B ${sufijoUnico()}`;
    await crearEventoApi(request, 'productorB', 'Fixture B', { titulo: deB });
    const productorB = await enCalendario('productorB');
    await expect(eventoEnGrilla(productorB, deB)).toBeVisible();
    await expect(productorB.getByText(titulo)).toHaveCount(0);

    // Por la API, con los ids en la mano, tampoco lo ve ni lo cambia.
    const [evento] = (await eventosApi(request, 'productorA', 'Fixture A')).filter((e) => e.titulo === titulo);
    const idA = await idEstablecimiento(request, await tokenPorClave(request, 'productorA'), 'Fixture A');
    const headers = { Authorization: `Bearer ${await tokenPorClave(request, 'productorB')}` };
    const hoy = hoyArgentina();
    const listar = await request.get(`/api/v1/establecimientos/${idA}/eventos`, { headers, params: { desde: hoy, hasta: hoy } });
    expect(listar.status(), 'listar').toBe(403);
    const editar = await request.put(`/api/v1/eventos/${evento.id}`, { headers, data: { ...evento, titulo: 'Cambiado por B' } });
    expect(editar.status(), 'editar').toBe(403);
    const eliminar = await request.delete(`/api/v1/eventos/${evento.id}`, { headers });
    expect(eliminar.status(), 'eliminar').toBe(403);
    expect(await eventosApi(request, 'productorA', 'Fixture A')).toContainEqual(evento);
  });

  for (const clave of ['camperoA', 'productorA']) {
    test(`Un evento del campero lo edita y elimina ${clave}`, async ({ request, enCalendario }) => {
      const titulo = `Recorrida ${sufijoUnico()}`;
      await crearEventoApi(request, 'camperoA', 'Fixture A', { titulo, tipo: 'MANEJO' });
      const page = await enCalendario(clave);

      await (await abrirDetalle(page, titulo)).getByRole('button', { name: 'Editar' }).click();
      const formulario = await formularioAbierto(page, 'Editar evento');
      await expect(formulario.getByLabel('Título')).toHaveValue(titulo);
      await formulario.getByLabel('Título').fill(`${titulo} editada`);
      await formulario.getByLabel('Hora', { exact: true }).fill('17:15');
      await formulario.getByRole('button', { name: 'Guardar cambios' }).click();
      await expect(page.getByText('Cambios guardados.')).toBeVisible();
      await expect(eventoEnGrilla(page, `17:15 ${titulo} editada`)).toBeVisible();

      await (await abrirDetalle(page, `${titulo} editada`)).getByRole('button', { name: 'Eliminar' }).click();
      const confirmacion = page.getByRole('dialog').filter({ hasText: 'Deja de verlo todo el establecimiento.' });
      await confirmacion.getByRole('button', { name: 'Eliminar' }).click();
      await expect(page.getByText('Evento eliminado.')).toBeVisible();
      await expect(eventoEnGrilla(page, titulo)).toHaveCount(0);
      expect((await eventosApi(request, 'camperoA', 'Fixture A')).filter((e) => e.titulo.startsWith(titulo))).toEqual([]);
    });
  }

  test('El veterinario ve el evento del campero sin los botones para cambiarlo', async ({ request, enCalendario }) => {
    const titulo = `Recorrida ${sufijoUnico()}`;
    await crearEventoApi(request, 'camperoA', 'Fixture A', { titulo, tipo: 'MANEJO' });
    const page = await enCalendario('veterinarioA');

    const detalle = await abrirDetalle(page, titulo);
    await expect(detalle.getByRole('button', { name: 'Cerrar' })).toBeVisible();
    await expect(detalle.getByRole('button', { name: 'Editar' })).toHaveCount(0);
    await expect(detalle.getByRole('button', { name: 'Eliminar' })).toHaveCount(0);
  });

  test('Si dos personas editan el mismo evento, la segunda se entera y no pisa el cambio', async ({ request, enCalendario }) => {
    const titulo = `Tacto ${sufijoUnico()}`;
    await crearEventoApi(request, 'camperoA', 'Fixture A', { titulo, tipo: 'REPRODUCTIVO' });
    const abrirEdicion = async (clave: string) => {
      const page = await enCalendario(clave);
      await (await abrirDetalle(page, titulo)).getByRole('button', { name: 'Editar' }).click();
      return { page, formulario: await formularioAbierto(page, 'Editar evento') };
    };
    const primera = await abrirEdicion('camperoA');
    const segunda = await abrirEdicion('productorA');

    await primera.formulario.getByLabel('Título').fill(`${titulo} del campero`);
    await primera.formulario.getByRole('button', { name: 'Guardar cambios' }).click();
    await expect(primera.page.getByText('Cambios guardados.')).toBeVisible();

    await segunda.formulario.getByLabel('Título').fill(`${titulo} del productor`);
    await segunda.formulario.getByRole('button', { name: 'Guardar cambios' }).click();
    const aviso = segunda.page.getByRole('dialog').filter({ has: segunda.page.getByRole('button', { name: 'Aceptar' }) });
    await expect(aviso).toContainText('Otra persona modificó o borró este evento');
    await aviso.getByRole('button', { name: 'Aceptar' }).click();

    // Cierra el formulario y muestra lo que guardó la primera.
    await expect(segunda.formulario).toHaveCount(0);
    await expect(eventoEnGrilla(segunda.page, `${titulo} del campero`)).toBeVisible();
    const guardados = (await eventosApi(request, 'productorA', 'Fixture A')).filter((e) => e.titulo.startsWith(titulo));
    expect(guardados.map((e) => e.titulo)).toEqual([`${titulo} del campero`]);
  });

  test('Al volver a la pestaña se ve lo que creó otra persona', async ({ request, enCalendario }) => {
    const titulo = `Revisar aguadas ${sufijoUnico()}`;
    const page = await enCalendario('camperoA');
    await crearEventoApi(request, 'productorA', 'Fixture A', { titulo });
    await expect(eventoEnGrilla(page, titulo)).toHaveCount(0);

    // Playwright deja todas las pestañas con foco, así que cambiar de pestaña no avisa: se dispara el mismo evento.
    await page.evaluate(() => window.dispatchEvent(new Event('focus')));
    await expect(eventoEnGrilla(page, titulo)).toBeVisible();
  });

  test('Al cambiar de establecimiento cambian los eventos', async ({ request, enCalendario }) => {
    const sufijo = sufijoUnico();
    const [deA, deB] = [`Evento de A ${sufijo}`, `Evento de B ${sufijo}`];
    await crearEventoApi(request, 'productorA', 'Fixture A', { titulo: deA });
    await crearEventoApi(request, 'productorB', 'Fixture B', { titulo: deB });
    const page = await enCalendario('productorAmbos');

    await seleccionarEstablecimiento(page, 'Fixture A');
    await expect(eventoEnGrilla(page, deA)).toBeVisible();
    await expect(page.getByText(deB)).toHaveCount(0);

    await seleccionarEstablecimiento(page, 'Fixture B');
    await expect(eventoEnGrilla(page, deB)).toBeVisible();
    await expect(page.getByText(deA)).toHaveCount(0);
  });
});

test.describe('Calendario - Roles sin acceso (UI)', () => {
  test('El administrador no tiene Calendario en el menú ni entra por la dirección', async ({ page }) => {
    await loginPorClave(page, 'admin');
    await expect(page).toHaveURL(/\/establecimientos$/);
    await expect(page.getByRole('link', { name: 'Usuarios', exact: true })).toBeVisible();
    await expect(page.getByRole('link', { name: 'Calendario' })).toHaveCount(0);

    await page.goto('/calendario');
    await expect(page).toHaveURL(/\/establecimientos$/);
    await expect(page.getByRole('heading', { name: 'Calendario' })).toHaveCount(0);
  });

  test('Un usuario pendiente no tiene Calendario en el menú ni entra por la dirección', async ({ page, request }) => {
    // Ninguna API deja a un usuario PENDIENTE: se registra como campero y se le cambia el rol en la base.
    const usuario = await crearEmpleado(request, 'productorA', 'Fixture A', 'CAMPERO');
    sql(`UPDATE usuarios SET rol = 'PENDIENTE' WHERE email = '${usuario.email}';`);
    const idA = await idEstablecimiento(request, await tokenPorClave(request, 'productorA'), 'Fixture A');
    await login(page, usuario.email, usuario.password);
    await expect(page).toHaveURL(/\/invitaciones$/);
    await expect(page.getByRole('link', { name: 'Calendario' })).toHaveCount(0);

    await page.goto('/calendario');
    await expect(page).toHaveURL(/\/invitaciones$/);
    await expect(page.getByRole('heading', { name: 'Calendario' })).toHaveCount(0);

    const hoy = hoyArgentina();
    const respuesta = await request.get(`/api/v1/establecimientos/${idA}/eventos`, {
      headers: { Authorization: `Bearer ${await tokenApi(request, usuario.email, usuario.password)}` },
      params: { desde: hoy, hasta: hoy },
    });
    expect(respuesta.status()).toBe(403);
  });
});
