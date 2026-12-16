import { describe, it, expect } from 'vitest';
import { render, screen } from '@testing-library/react';
import SexoIcono from './SexoIcono';

describe('SexoIcono', () => {
  it('muestra ♀ con nombre accesible "Hembra"', () => {
    render(<SexoIcono sexo="HEMBRA" />);
    expect(screen.getByRole('img', { name: 'Hembra' })).toHaveTextContent('♀');
  });

  it('muestra ♂ con nombre accesible "Macho"', () => {
    render(<SexoIcono sexo="MACHO" />);
    expect(screen.getByRole('img', { name: 'Macho' })).toHaveTextContent('♂');
  });
});
