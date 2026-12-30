import { test, expect, type Page } from '@playwright/test';
import { obtenerEstablecimientoSeleccionado, obtenerUsuarioPorClave, tokenPorClave } from '../helpers';

/**
 * H0014 - Página de callback OAuth2 (/oauth2/callback) con un token simulado: es la página a la que el backend
 * redirige después del login con Google. El token es un JWT real obtenido por la API de login, así la app puede
 * cargar datos después del callback. El login real con Google no se automatiza: se valida a mano y se deja evidencia.
 */
/** Toca el botón de login con Google. En lugar de Google y del backend, una página que vuelve al callback. */
async function loginConGoogle(page: Page, token: string, email: string, rol: string) {
  await page.goto('/login');
  const vuelta = new URL(`/oauth2/callback?token=${token}&email=${encodeURIComponent(email)}&rol=${rol}`, page.url()).href;
  await page.route('**/oauth2/authorization/google', (ruta) =>
    ruta.fulfill({ contentType: 'text/html', body: `<script>location.replace(${JSON.stringify(vuelta)})</script>` }));
  await page.getByRole('link', { name: 'Iniciar sesión con Google' }).click();
}

test.describe('H0014 - Callback OAuth2 (UI)', () => {
  test('H0014-01 - Callback con token de un usuario de establecimiento', async ({ page, request }) => {
    const usuario = obtenerUsuarioPorClave('productorA');
    const token = await tokenPorClave(request, 'productorA');

    await loginConGoogle(page, token, usuario.email, 'PRODUCTOR');

    await expect(page).toHaveURL(/\/dashboard/, { timeout: 15000 });
    await expect.poll(() => obtenerEstablecimientoSeleccionado(page)).toBe('Fixture A');
  });

  test('H0014-07 - Callback con token del administrador', async ({ page, request }) => {
    const usuario = obtenerUsuarioPorClave('admin');
    const token = await tokenPorClave(request, 'admin');

    await loginConGoogle(page, token, usuario.email, 'ADMINISTRADOR');

    await expect(page).toHaveURL(/\/establecimientos$/, { timeout: 15000 });
    await expect(page.getByRole('heading', { name: 'Establecimientos', exact: true })).toBeVisible();
  });

  test('Un link con el token de otra persona no inicia sesión', async ({ page, request }) => {
    const token = await tokenPorClave(request, 'productorA');

    await page.goto(`/oauth2/callback?token=${token}&email=otra@persona.com&rol=PRODUCTOR`);

    await expect(page).toHaveURL(/\/login/);
    await expect(page.getByRole('alert')).toContainText('Iniciá sesión de nuevo');
    await page.goto('/dashboard');
    await expect(page).toHaveURL(/\/login/);
  });

  test('H0014-03 - Callback con error del backend (usuario sin invitación)', async ({ page }) => {
    const error = 'No se puede registrar mediante SSO sin una invitación previa.';

    await page.goto(`/oauth2/callback?error=${encodeURIComponent(error)}`);

    await expect(page).toHaveURL(/\/login/);
    await expect(page.getByRole('alert')).toContainText(error);
  });

  test('H0014-08 - Callback sin token', async ({ page }) => {
    await page.goto('/oauth2/callback');

    await expect(page).toHaveURL(/\/login/);
    await expect(page.getByRole('alert')).toContainText(/problema al iniciar sesión con Google/i);
  });
});
