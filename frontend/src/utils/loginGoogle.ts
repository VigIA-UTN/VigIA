const EN_CURSO = 'vigia-login-google';

/** Va en el click de los botones de login con Google: la vuelta se acepta solo en la pestaña que lo empezó. */
export function empezarLoginGoogle(): void {
  sessionStorage.setItem(EN_CURSO, '1');
}

/** Sirve una sola vez. */
export function tomarLoginGoogle(): boolean {
  const enCurso = sessionStorage.getItem(EN_CURSO) !== null;
  sessionStorage.removeItem(EN_CURSO);
  return enCurso;
}
