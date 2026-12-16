import type { Sexo } from '../api/animalesApi';

const ICONO: Record<Sexo, { simbolo: string; nombre: string; color: string }> = {
  HEMBRA: { simbolo: '♀', nombre: 'Hembra', color: '#c2185b' },
  MACHO: { simbolo: '♂', nombre: 'Macho', color: '#1565c0' },
};

/** ♀/♂ con nombre accesible: el símbolo solo no se lee bien en un lector de pantalla. */
export default function SexoIcono({ sexo }: { sexo: Sexo }) {
  const { simbolo, nombre, color } = ICONO[sexo];
  return (
    <span role="img" aria-label={nombre} title={nombre} style={{ color, fontWeight: 600 }}>
      {simbolo}
    </span>
  );
}
