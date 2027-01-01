import { describe, expect, it } from 'vitest';
import type { AlertaResponse, VentanaInseminacionResponse } from '../api/alertaApi';
import { describirFila, tiempoVentana } from './colaAtencion';

const AHORA = new Date('2026-12-31T12:00:00').getTime();
const umbrales = { horasVentanaPorVencer: 6, horasSaludSinAtender: 24 };

const alerta = (tipo: string, horas = 1, resto: Partial<AlertaResponse> = {}): AlertaResponse => ({
    id: 1, tipo, animalId: 1, estado: 'PENDIENTE', accionRecomendada: '',
    tsGeneracion: new Date(AHORA - horas * 3600e3).toISOString(), ...resto,
});
const ventana = (horas: number, estado: VentanaInseminacionResponse['estado'] = 'ACTIVA'): VentanaInseminacionResponse =>
    ({ tiempoRestanteSegundos: horas * 3600, porcentajeTranscurrido: 0, proximaAVencer: false, horasPorVencer: 6, estado });
const fila = (a: AlertaResponse, v: VentanaInseminacionResponse | null = null, rol = 'PRODUCTOR', recibidoEn = AHORA) =>
    describirFila({ alerta: a, ventana: v }, umbrales, recibidoEn, AHORA, rol);

describe('describirFila', () => {
    it('una ventana que todavía no abrió no se presenta como urgente ni pide inseminar', () => {
        expect(fila(alerta('CELO'), ventana(2, 'FUTURA'))).toMatchObject({ tiempo: 'Abre en 2 h', nivel: 'futura', destacar: false });
    });

    it('destaca las ventanas abiertas con hasta 6 horas', () => {
        expect(fila(alerta('CELO'), ventana(2))).toMatchObject({ nivel: 'urgente', destacar: true });
        expect(fila(alerta('CELO'), ventana(6))).toMatchObject({ nivel: 'urgente', destacar: true });
        expect(fila(alerta('CELO'), ventana(6.1))).toMatchObject({ nivel: 'ok', destacar: false });
    });

    it('un celo confirmado pide cargar la inseminación', () => {
        expect(fila(alerta('CELO', 1, { estado: 'CONFIRMADA' }), ventana(2)))
            .toMatchObject({ boton: 'Cargar', destacar: true, aviso: 'Falta inseminar' });
    });

    it('en la última hora muestra los minutos', () => {
        expect(fila(alerta('CELO'), ventana(40 / 60)).tiempo).toBe('40 min restantes');
    });

    it('descuenta el tiempo que pasó desde que respondió el backend', () => {
        expect(fila(alerta('CELO'), ventana(2), 'PRODUCTOR', AHORA - 30 * 60e3).tiempo).toBe('1 h 30 min restantes');
        expect(fila(alerta('CELO'), ventana(1), 'PRODUCTOR', AHORA - 2 * 3600e3))
            .toMatchObject({ tiempo: 'Ventana vencida', destacar: false });
    });

    it.each([
        ['FUERA_DE_PERIMETRO', 'PERÍMETRO', true],
        ['ABIGEATO', 'POSIBLE ROBO', true],
        ['AISLAMIENTO_SOCIAL', 'AISLAMIENTO', false],
        ['SALUD', 'SALUD', false],
    ])('%s se rotula %s aunque sea vieja', (tipo, etiqueta, destacar) => {
        expect(fila(alerta(tipo, 50))).toMatchObject({ tipo: etiqueta, destacar, boton: 'Atender', tiempo: 'Hace 2 d 2 h' });
    });

    it('avisa solo lo que se sale de lo común: sin señal, también con el celo confirmado', () => {
        const sinSenial = { datoPosiblementeDesactualizado: true };
        expect(fila(alerta('CELO', 1, { accionRecomendada: 'Realizar inseminación artificial.' }), ventana(2)).aviso).toBeNull();
        expect(fila(alerta('CELO', 1, sinSenial), ventana(2)).aviso).toBe('Sin señal: verificá en campo');
        expect(fila(alerta('CELO', 1, { ...sinSenial, estado: 'CONFIRMADA' }), ventana(2)).aviso)
            .toBe('Falta inseminar · Sin señal: verificá en campo');
    });

    it('el anestro no lleva ventana aunque su disparador sea celo', () => {
        expect(fila(alerta('CELO', 40, { subtipo: 'Anestro Detectado' }))).toMatchObject({ tipo: 'ANESTRO', destacar: false });
    });

    it('al campero le dice quién procesa una alerta sanitaria, y las demás las atiende', () => {
        expect(fila(alerta('SALUD'), null, 'CAMPERO')).toMatchObject({ boton: 'Ver', aviso: expect.stringContaining('veterinario') });
        expect(fila(alerta('CELO'), ventana(2), 'CAMPERO').boton).toBe('Atender');
    });
});

it('tiempoVentana: una ventana vencida no dice "0 min restantes"', () => {
    expect(tiempoVentana('VENCIDA', 0, 6).tiempo).toBe('Ventana vencida');
});
