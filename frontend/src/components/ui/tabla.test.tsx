import { describe, it, expect } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import SortableTh from './SortableTh';
import { useSort } from './useSort';

const FILAS = [
  { id: 1, nombre: 'Beto', apellido: 'Paz', peso: 30 },
  { id: 2, nombre: 'Ana', apellido: 'Sosa', peso: null },
  { id: 3, nombre: 'Ana', apellido: 'Gil', peso: 9 },
];

function Tabla() {
  const { ordenadas, orden } = useSort(FILAS, { completo: (f) => `${f.nombre} ${f.apellido}` });
  return (
    <table>
      <thead><tr>
        <SortableTh campo="completo" orden={orden}>Nombre</SortableTh>
        <SortableTh campo="peso" orden={orden}>Peso</SortableTh>
      </tr></thead>
      <tbody>{ordenadas.map((f) => <tr key={f.id}><td data-testid="fila">{f.id}</td></tr>)}</tbody>
    </table>
  );
}

const ids = () => screen.getAllByTestId('fila').map((e) => e.textContent).join('');

describe('useSort + SortableTh', () => {
  it('alterna ascendente, descendente y el orden original', async () => {
    render(<Tabla />);
    const boton = screen.getByRole('button', { name: 'Nombre' });
    const th = screen.getByRole('columnheader', { name: 'Nombre' });
    expect(ids()).toBe('123');
    await userEvent.click(boton);
    expect(ids()).toBe('321');
    expect(th).toHaveAttribute('aria-sort', 'ascending');
    await userEvent.click(boton);
    expect(ids()).toBe('123');
    expect(th).toHaveAttribute('aria-sort', 'descending');
    await userEvent.click(boton);
    expect(th).toHaveAttribute('aria-sort', 'none');
  });

  it('ordena números, con los vacíos como en las páginas actuales, y arranca ascendente al cambiar de columna', async () => {
    render(<Tabla />);
    await userEvent.click(screen.getByRole('button', { name: 'Nombre' }));
    await userEvent.click(screen.getByRole('button', { name: 'Peso' }));
    expect(ids()).toBe('231');
  });

  it('se ordena con el teclado', async () => {
    render(<Tabla />);
    await userEvent.tab();
    await userEvent.keyboard('{Enter}');
    expect(ids()).toBe('321');
  });
});
