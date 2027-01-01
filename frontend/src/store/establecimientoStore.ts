import { create } from 'zustand';
import { persist, createJSONStorage } from 'zustand/middleware';
import { getEstablecimientos } from '../api/establecimientosApi';

export interface EstablecimientoInfo {
  id: number;
  nombre: string;
  activo: boolean;
  latitud?: number;
  longitud?: number;
}

interface EstablecimientoState {
  establecimientos: EstablecimientoInfo[];
  selectedId: number | null;
  /** Carga de la lista: la pide la barra de navegación y la puede reintentar una página. */
  carga: 'cargando' | 'lista' | 'error';

  cargarEstablecimientos: () => Promise<void>;
  setEstablecimientos: (list: EstablecimientoInfo[]) => void;
  setSelectedId: (id: number) => void;
  clear: () => void;
}

export const useEstablecimientoStore = create<EstablecimientoState>()(
  persist(
    (set, get) => ({
      establecimientos: [],
      selectedId: null,
      carga: 'cargando',

      cargarEstablecimientos: async () => {
        set({ carga: 'cargando' });
        try {
          const data = await getEstablecimientos();
          get().setEstablecimientos(
            data.map((e) => ({ id: e.id, nombre: e.nombre, activo: e.activo, latitud: e.latitud, longitud: e.longitud }))
          );
          set({ carga: 'lista' });
        } catch {
          set({ carga: 'error' });
        }
      },

      setEstablecimientos: (list) =>
        set((state) => {
          // If nothing is selected yet, or the current selection is not in the new list,
          // auto-select the first active one.
          const activeList = list.filter((e) => e.activo);
          const currentStillValid = state.selectedId != null && activeList.some((e) => e.id === state.selectedId);
          return {
            establecimientos: list,
            selectedId: currentStillValid ? state.selectedId : (activeList[0]?.id ?? null),
          };
        }),

      setSelectedId: (id) => set({ selectedId: id }),

      clear: () => set({ establecimientos: [], selectedId: null, carga: 'cargando' }),
    }),
    {
      name: 'vigia-establecimiento',
      storage: createJSONStorage(() => sessionStorage),
      partialize: ({ establecimientos, selectedId }) => ({ establecimientos, selectedId }),
    }
  )
);
