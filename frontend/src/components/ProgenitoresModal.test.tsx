import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent } from '@testing-library/react';
import ProgenitoresModal from './ProgenitoresModal';
import { editarProgenitores, getIndividuos } from '../api/genealogiaApi';
import type { AnimalResponse } from '../api/animalesApi';

vi.mock('../api/genealogiaApi', async () => {
  const actual = await vi.importActual<typeof import('../api/genealogiaApi')>('../api/genealogiaApi');
  return { ...actual, getIndividuos: vi.fn(), editarProgenitores: vi.fn() };
});

const mockGetIndividuos = vi.mocked(getIndividuos);
const mockEditar = vi.mocked(editarProgenitores);

const animal = {
  id: 10, individuoId: 30, establecimientoId: 7, idCaravanaOficial: 'CRIA', sexo: 'HEMBRA',
  madre: { individuoId: 1, animalId: 101, nombre: 'M-1', sexo: 'HEMBRA', activo: true }, padre: null,
} as unknown as AnimalResponse;

describe('ProgenitoresModal', () => {
  beforeEach(() => {
    mockGetIndividuos.mockReset();
    mockEditar.mockReset();
    mockGetIndividuos.mockImplementation(async (_est, sexo) => sexo === 'HEMBRA'
      ? [{ individuoId: 1, animalId: 101, nombre: 'M-1', sexo: 'HEMBRA', activo: true }]
      : [{ individuoId: 2, animalId: 102, nombre: 'T-2', sexo: 'MACHO', activo: true }]);
  });

  it('arranca con los progenitores actuales y guarda los elegidos', async () => {
    const actualizado = { ...animal, padre: { individuoId: 2, animalId: 102, nombre: 'T-2', sexo: 'MACHO', activo: true } };
    mockEditar.mockResolvedValue(actualizado as AnimalResponse);
    const onSaved = vi.fn();

    render(<ProgenitoresModal show animal={animal} onHide={() => {}} onSaved={onSaved} />);
    await screen.findByRole('option', { name: 'T-2' });
    expect(screen.getByLabelText('Madre')).toHaveValue('1');

    fireEvent.change(screen.getByLabelText('Padre'), { target: { value: '2' } });
    fireEvent.click(screen.getByRole('button', { name: 'Guardar' }));

    await vi.waitFor(() => expect(onSaved).toHaveBeenCalledWith(actualizado));
    expect(mockEditar).toHaveBeenCalledWith(10, { madreId: 1, padreId: 2 });
  });

  it('muestra el error del servidor y no cierra', async () => {
    mockEditar.mockRejectedValue({ isAxiosError: true, response: { data: { message: 'La madre no puede ser descendiente del animal.' } } });
    const onSaved = vi.fn();

    render(<ProgenitoresModal show animal={animal} onHide={() => {}} onSaved={onSaved} />);
    await screen.findByRole('option', { name: 'T-2' });
    fireEvent.click(screen.getByRole('button', { name: 'Guardar' }));

    expect(await screen.findByText('La madre no puede ser descendiente del animal.')).toBeInTheDocument();
    expect(onSaved).not.toHaveBeenCalled();
  });
});
