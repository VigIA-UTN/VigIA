import { describe, it, expect } from 'vitest';
import { mensajeDeError } from './errores';

const conRespuesta = (data: unknown) => ({ isAxiosError: true, response: { data } });

describe('mensajeDeError', () => {
  it('usa el texto plano que devuelve AnimalController', () => {
    expect(mensajeDeError(conRespuesta('La madre tiene que ser hembra.'), 'x')).toBe('La madre tiene que ser hembra.');
  });

  it('usa message del cuerpo JSON de GlobalExceptionHandler', () => {
    expect(mensajeDeError(conRespuesta({ status: 400, message: 'El padre tiene que ser macho.' }), 'x'))
      .toBe('El padre tiene que ser macho.');
  });

  it('cae en el mensaje por defecto sin respuesta o con un cuerpo vacío', () => {
    expect(mensajeDeError(new Error('Network Error'), 'Error al guardar.')).toBe('Error al guardar.');
    expect(mensajeDeError(conRespuesta(''), 'Error al guardar.')).toBe('Error al guardar.');
    expect(mensajeDeError(conRespuesta({}), 'Error al guardar.')).toBe('Error al guardar.');
  });

  it('no muestra la página HTML de un proxy', () => {
    expect(mensajeDeError(conRespuesta('<html><h1>502 Bad Gateway</h1></html>'), 'Error al guardar.')).toBe('Error al guardar.');
  });
});
