// Arma public/manual.html, el "Ayuda" de la app, a partir de docs/manual-usuario/manual.md: `npm run manual`.
// Sin portada ni historial (son de la carpeta final) y sin capturas, que no se versionan.
import { execSync } from 'node:child_process';
import { readFileSync, writeFileSync } from 'node:fs';

const md = readFileSync(new URL('../../docs/manual-usuario/manual.md', import.meta.url), 'utf8').replaceAll('\r\n', '\n');
const texto = md.slice(md.search(/^# 1\. /m))
  .replace(/^!\[.*\n+/gm, '').replace(/^\*Imagen \d+:.*\n+/gm, '').replace(/^\(Ver Imagen .*\n+/gm, '')
  .replace(/\bver (\d+(?:\.\d+)+)/g, 'ver [$1](#s$1)');

const indice = [];
const cuerpo = execSync('npx --yes marked@16.4.1 --gfm', { input: texto, encoding: 'utf8' })
  .replace(/<h([1-3])>(.*?)<\/h\1>/g, (_, nivel, titulo) => {
    const id = `s${titulo.match(/^[\d.]*\d/)?.[0] ?? titulo.match(/^Anexo (\w)/)?.[1]}`;
    if (nivel < 3) indice.push(`<li class="n${nivel}"><a href="#${id}">${titulo}</a></li>`);
    return `<h${+nivel + 1} id="${id}">${titulo}</h${+nivel + 1}>`;
  })
  .replaceAll('<table>', '<div class="tabla" tabindex="0"><table>').replaceAll('</table>', '</table></div>');

writeFileSync(new URL('../public/manual.html', import.meta.url), `<!DOCTYPE html>
<!-- Generado por "npm run manual" desde docs/manual-usuario/manual.md: no editar a mano. -->
<html lang="es-AR">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <link rel="icon" type="image/png" href="/favicon.png" />
  <title>Manual de usuario - VigIA</title>
  <style>
    body { font-family: system-ui, sans-serif; max-width: 760px; margin: 40px auto; padding: 0 20px; line-height: 1.6; color: #1A3558; }
    h1 { font-size: 2rem; font-weight: 500; }
    h2 { font-size: 1.6rem; margin-top: 3rem; }
    h3 { font-size: 1.25rem; margin-top: 2.5rem; }
    h4 { font-size: 1.05rem; margin-top: 2rem; }
    a { color: #1F5FA8; }
    :focus-visible { outline: 2px solid #1A3558; outline-offset: 2px; }
    nav ul { list-style: none; padding: 0; }
    nav a { display: inline-block; padding: 6px 0; }
    .n2 { padding-left: 20px; }
    .tabla { overflow-x: auto; }
    table { border-collapse: collapse; width: 100%; font-size: 0.9rem; }
    th, td { border: 1px solid #CBD5E1; padding: 8px 10px; text-align: left; vertical-align: top; }
    th { background: #F4F6F9; }
  </style>
</head>
<body>
  <h1>Manual de usuario de VigIA</h1>
  <nav aria-label="Índice"><ul>
${indice.join('\n')}
  </ul></nav>
  <main>
${cuerpo}  </main>
</body>
</html>
`);
