-- Los toros pasan a poder registrarse. Hasta ahora el sistema solo tuvo vacas: las filas existentes quedan HEMBRA.
-- El DEFAULT queda para los INSERT por SQL (fixtures) que no mandan sexo.
ALTER TABLE animales
    ADD COLUMN sexo VARCHAR(10) NOT NULL DEFAULT 'HEMBRA'
        CONSTRAINT chk_animales_sexo CHECK (sexo IN ('HEMBRA', 'MACHO'));
