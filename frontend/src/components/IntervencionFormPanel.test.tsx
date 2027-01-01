import { expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import IntervencionFormPanel from './IntervencionFormPanel';
import DialogHost from './DialogHost';
import { intervenirAlerta, type AlertaResponse } from '../api/alertaApi';

vi.mock('../api/alertaApi', async (original) => ({
  ...(await original<typeof import('../api/alertaApi')>()), intervenirAlerta: vi.fn(),
}));

it('recibe el foco, y Escape pregunta antes de perder lo escrito', async () => {
  const onClose = vi.fn();
  render(<>
    <IntervencionFormPanel alerta={{ id: 9, tipo: 'CELO', animalId: 5 } as AlertaResponse} animalName="Lucero" onClose={onClose} onSuccess={vi.fn()} />
    <DialogHost />
  </>);
  expect(screen.getByRole('dialog', { name: 'Registrar inseminación' })).toHaveFocus();
  expect(screen.queryByLabelText(/Tipo de intervención/)).not.toBeInTheDocument();
  // Debajo del diálogo de Bootstrap (1055): si no, la pregunta de cierre queda tapada.
  expect(Number(screen.getByRole('dialog').style.zIndex)).toBeLessThan(1055);

  fireEvent.change(screen.getByLabelText(/Descripción/), { target: { value: 'Toro 12' } });
  fireEvent.keyDown(document.body, { key: 'Escape' });
  // El mismo Escape no cierra la pregunta que acaba de abrir.
  const seguir = await screen.findByRole('button', { name: 'Seguir editando' });
  await waitFor(() => expect(seguir).toHaveFocus());
  fireEvent.click(seguir);
  await waitFor(() => expect(screen.queryByText('¿Cerrar sin guardar?')).not.toBeInTheDocument());
  expect(onClose).not.toHaveBeenCalled();

  fireEvent.change(screen.getByLabelText(/Descripción/), { target: { value: '' } });
  fireEvent.keyDown(document.body, { key: 'Escape' });
  await waitFor(() => expect(onClose).toHaveBeenCalled());
});

it('una inseminación se registra sin descripción, y el toro va en ella', async () => {
  vi.mocked(intervenirAlerta).mockResolvedValue({} as AlertaResponse);
  render(<IntervencionFormPanel alerta={{ id: 9, tipo: 'CELO', animalId: 5 } as AlertaResponse} animalName="Lucero" onClose={vi.fn()} onSuccess={vi.fn()} />);
  const registrar = screen.getByRole('button', { name: 'Registrar inseminación' });
  expect(registrar).toBeEnabled();

  fireEvent.change(screen.getByLabelText(/Toro o pajuela/), { target: { value: 'Angus 12' } });
  fireEvent.change(screen.getByLabelText('Fecha y hora'), { target: { value: '2999-01-01T10:00' } });
  fireEvent.click(registrar);
  expect(await screen.findByRole('alert')).toHaveTextContent('La fecha no puede ser futura.');
  expect(intervenirAlerta).not.toHaveBeenCalled();

  fireEvent.change(screen.getByLabelText('Fecha y hora'), { target: { value: '' } });
  fireEvent.click(registrar);

  await waitFor(() => expect(intervenirAlerta).toHaveBeenCalledWith(9, expect.objectContaining({ tipo: 'INSEMINACION', descripcion: 'Toro: Angus 12' })));
});
