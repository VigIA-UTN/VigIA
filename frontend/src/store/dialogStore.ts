import { create } from 'zustand';

// Reemplazo de window.alert / window.confirm con modals propios.
// Uso: `await showAlert('mensaje')` o `if (!(await showConfirm('¿Seguro?'))) return;`
// El <DialogHost /> montado en App renderiza el primer diálogo de la cola.

export type DialogVariant = 'info' | 'success' | 'error' | 'warning';

export interface DialogOptions {
  title?: string;
  variant?: DialogVariant;
  confirmText?: string;
  cancelText?: string;
  // Pinta el botón de confirmación en rojo (acciones destructivas)
  danger?: boolean;
}

export interface DialogRequest extends DialogOptions {
  id: number;
  kind: 'alert' | 'confirm';
  message: string;
  resolve: (value: boolean) => void;
}

export interface AccionAviso {
  texto: string;
  alPresionar: () => void;
}

interface DialogState {
  queue: DialogRequest[];
  /** Aviso que no espera respuesta; `id` distingue dos con el mismo texto. */
  aviso: ({ id: number; texto: string; accion?: AccionAviso }) | null;
  push: (req: DialogRequest) => void;
  close: (id: number, value: boolean) => void;
}

let nextId = 1;

export const useDialogStore = create<DialogState>()((set, get) => ({
  queue: [],
  aviso: null,

  push: (req) => set((state) => ({ queue: [...state.queue, req] })),

  close: (id, value) => {
    const req = get().queue.find((d) => d.id === id);
    if (!req) return;
    set((state) => ({ queue: state.queue.filter((d) => d.id !== id) }));
    req.resolve(value);
  },
}));

export function showAlert(message: string, options: DialogOptions = {}): Promise<void> {
  return new Promise((resolve) => {
    useDialogStore.getState().push({
      ...options,
      id: nextId++,
      kind: 'alert',
      message,
      resolve: () => resolve(),
    });
  });
}

export function showConfirm(message: string, options: DialogOptions = {}): Promise<boolean> {
  return new Promise((resolve) => {
    useDialogStore.getState().push({
      ...options,
      id: nextId++,
      kind: 'confirm',
      message,
      resolve,
    });
  });
}

/**
 * Avisa que una acción salió bien, sin interrumpir: se va solo. Para algo que hay que leer, `showAlert`.
 * Con `accion` ofrece el paso siguiente: recibe el foco y se queda hasta que se use o se cierre.
 */
export const showAviso = (texto: string | null, accion?: AccionAviso) =>
  useDialogStore.setState({ aviso: texto ? { id: nextId++, texto, accion } : null });
