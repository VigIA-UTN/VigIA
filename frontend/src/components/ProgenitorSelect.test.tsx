import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent } from '@testing-library/react';
import ProgenitorSelect from './ProgenitorSelect';
import { getIndividuos, type IndividuoResumen } from '../api/genealogiaApi';

vi.mock('../api/genealogiaApi', async () => {
  const actual = await vi.importActual<typeof import('../api/genealogiaApi')>('../api/genealogiaApi');
  return { ...actual, getIndividuos: vi.fn() };
});

const mockGetIndividuos = vi.mocked(getIndividuos);

const vaca = (individuoId: number, nombre: string, activo = true): IndividuoResumen =>
  ({ individuoId, animalId: individuoId + 100, nombre, sexo: 'HEMBRA', activo });

describe('ProgenitorSelect', () => {
  beforeEach(() => mockGetIndividuos.mockReset());

  it('pide solo el sexo del progenitor, no se ofrece a sí mismo y marca las bajas', async () => {
    mockGetIndividuos.mockResolvedValue([vaca(1, 'A-1'), vaca(2, 'A-2 · Lola', false), vaca(3, 'YO')]);

    render(<ProgenitorSelect establecimientoId={7} rol="MADRE" value={null} onChange={() => {}} excluirIndividuoId={3} />);

    expect(await screen.findByRole('option', { name: 'A-2 · Lola (baja)' })).toBeInTheDocument();
    expect(mockGetIndividuos).toHaveBeenCalledWith(7, 'HEMBRA');
    expect(screen.getByRole('option', { name: 'A-1' })).toBeInTheDocument();
    expect(screen.queryByRole('option', { name: 'YO' })).not.toBeInTheDocument();
    expect(screen.getByRole('option', { name: 'Desconocida' })).toBeInTheDocument();
  });

  it('devuelve el individuoId elegido, y null para "Desconocido"', async () => {
    mockGetIndividuos.mockResolvedValue([{ ...vaca(5, 'T-5'), sexo: 'MACHO' }]);
    const onChange = vi.fn();

    render(<ProgenitorSelect establecimientoId={7} rol="PADRE" value={null} onChange={onChange} />);
    const select = await screen.findByLabelText('Padre');
    await screen.findByRole('option', { name: 'T-5' });
    expect(mockGetIndividuos).toHaveBeenCalledWith(7, 'MACHO');

    fireEvent.change(select, { target: { value: '5' } });
    expect(onChange).toHaveBeenLastCalledWith(5);
    fireEvent.change(select, { target: { value: '' } });
    expect(onChange).toHaveBeenLastCalledWith(null);
  });
});
