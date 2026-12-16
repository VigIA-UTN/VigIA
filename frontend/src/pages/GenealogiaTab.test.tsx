import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import GenealogiaTab from './GenealogiaTab';
import { getArbol, getExternos, getIndividuos, type ArbolGenealogico } from '../api/genealogiaApi';
import type { AnimalResponse } from '../api/animalesApi';

vi.mock('../api/genealogiaApi', async () => {
  const actual = await vi.importActual<typeof import('../api/genealogiaApi')>('../api/genealogiaApi');
  return { ...actual, getArbol: vi.fn(), getExternos: vi.fn(), getIndividuos: vi.fn() };
});

const mockGetArbol = vi.mocked(getArbol);

const animal = { id: 10, individuoId: 30, establecimientoId: 7, idCaravanaOficial: 'LOLA', sexo: 'HEMBRA' } as AnimalResponse;

const ind = (individuoId: number, nombre: string, animalId: number | null, sexo: 'HEMBRA' | 'MACHO', activo: boolean | null = true) =>
  ({ individuoId, animalId, nombre, sexo, activo });

// LOLA = CONDESA (baja) x Trueno (externo). CONDESA = PRINCESA x desconocido.
const arbol: ArbolGenealogico = {
  generaciones: 4,
  raiz: {
    individuo: ind(30, 'LOLA', 10, 'HEMBRA'),
    madre: {
      individuo: ind(31, 'CONDESA', 11, 'HEMBRA', false),
      madre: { individuo: ind(32, 'PRINCESA', 12, 'HEMBRA', false), madre: null, padre: null },
      padre: null,
    },
    padre: { individuo: ind(40, 'Trueno (11HO12020)', null, 'MACHO', null), madre: null, padre: null },
  },
  descendencia: [ind(50, 'CRIA', 13, 'HEMBRA'), ind(51, 'VIEJA', 14, 'MACHO', false)],
  completitud: [
    { generacion: 1, conocidos: 2, posibles: 2 },
    { generacion: 2, conocidos: 1, posibles: 4 },
    { generacion: 3, conocidos: 0, posibles: 8 },
    { generacion: 4, conocidos: 0, posibles: 16 },
  ],
};

const renderTab = (rol: string) => render(
  <MemoryRouter><GenealogiaTab animal={animal} rol={rol} onAnimalUpdated={() => {}} /></MemoryRouter>);

describe('GenealogiaTab', () => {
  beforeEach(() => {
    mockGetArbol.mockReset();
    mockGetArbol.mockResolvedValue(arbol);
    vi.mocked(getIndividuos).mockResolvedValue([]);
  });

  it('dibuja el árbol: los del campo enlazan a su ficha, los desconocidos son una caja punteada', async () => {
    renderTab('CAMPERO');

    const arbolEl = await screen.findByRole('region', { name: 'Árbol genealógico' });
    expect(mockGetArbol).toHaveBeenCalledWith(10, 4);
    expect(within(arbolEl).getByRole('link', { name: /CONDESA/ })).toHaveAttribute('href', '/animales/11?tab=genealogia');
    expect(within(arbolEl).getAllByText('(baja)', { exact: false })).toHaveLength(2);
    // Una caja punteada por progenitor desconocido, sin subárbol detrás: el padre de CONDESA, los dos de PRINCESA y
    // los dos de Trueno.
    expect(within(arbolEl).getAllByText('Desconocido')).toHaveLength(3);
    expect(within(arbolEl).getAllByText('Desconocida')).toHaveLength(2);
    // El campero no edita: el externo no es un botón y no hay "Editar progenitores".
    expect(within(arbolEl).getByText('Trueno (11HO12020)').closest('button')).toBeNull();
    expect(screen.queryByRole('button', { name: /Editar progenitores/ })).not.toBeInTheDocument();
  });

  it('muestra la completitud y la descendencia, con las bajas', async () => {
    renderTab('PRODUCTOR');
    await screen.findByRole('region', { name: 'Árbol genealógico' });

    expect(screen.getByText('Padres')).toBeInTheDocument();
    expect(screen.getByText('2/2')).toBeInTheDocument();
    expect(screen.getByText('1/4')).toBeInTheDocument();
    const descendencia = screen.getByRole('list', { name: 'Descendencia' });
    expect(within(descendencia).getByRole('link', { name: /CRIA/ })).toHaveAttribute('href', '/animales/13?tab=genealogia');
    expect(within(descendencia).getByText(/VIEJA/).textContent).toContain('(baja)');
  });

  it('cambia la cantidad de generaciones', async () => {
    renderTab('CAMPERO');
    await screen.findByRole('region', { name: 'Árbol genealógico' });

    fireEvent.change(screen.getByLabelText('Generaciones'), { target: { value: '6' } });
    await vi.waitFor(() => expect(mockGetArbol).toHaveBeenLastCalledWith(10, 6));
  });

  it('productor y veterinario editan progenitores y abren el externo en su modal', async () => {
    vi.mocked(getExternos).mockResolvedValue([{
      id: 40, nombre: 'Trueno', codigoNaab: '11HO12020', registro: null, sexo: 'MACHO', raza: 'Holando',
      fechaNacimiento: null, disponibleServicio: true, madre: null, padre: null,
    }]);
    renderTab('VETERINARIO');
    await screen.findByRole('region', { name: 'Árbol genealógico' });

    expect(screen.getByRole('button', { name: /Editar progenitores/ })).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /Trueno \(11HO12020\)/ }));
    expect(await screen.findByRole('dialog', { name: 'Editar externo' })).toBeInTheDocument();
    expect(screen.getByLabelText('Nombre*')).toHaveValue('Trueno');
  });

  it('en una vaca ofrece "Evaluar apareamiento"; en un toro no', async () => {
    const { unmount } = renderTab('CAMPERO');
    expect(await screen.findByRole('link', { name: /Evaluar apareamiento/ }))
      .toHaveAttribute('href', '/apareamientos?hembraId=10');
    unmount();

    render(<MemoryRouter><GenealogiaTab animal={{ ...animal, sexo: 'MACHO' }} rol="PRODUCTOR" onAnimalUpdated={() => {}} /></MemoryRouter>);
    await screen.findByRole('region', { name: 'Árbol genealógico' });
    expect(screen.queryByRole('link', { name: /Evaluar apareamiento/ })).not.toBeInTheDocument();
  });
});
