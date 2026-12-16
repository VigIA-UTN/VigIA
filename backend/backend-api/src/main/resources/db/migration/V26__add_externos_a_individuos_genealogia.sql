-- Registros externos del pedigrí: toros de IA y ancestros que nunca estuvieron en el campo. Un externo es un
-- individuo al que no apunta ningún animal; los del campo dejan estas columnas en null y las leen de animales.
ALTER TABLE individuos_genealogia
    ADD COLUMN nombre                  VARCHAR(255),
    -- Código NAAB de un toro de IA, como se escribió (p. ej. 007HO12345)...
    ADD COLUMN codigo_naab             VARCHAR(30),
    -- ...y normalizado para comparar: sin espacios, en mayúsculas y sin los ceros a la izquierda del centro de IA.
    ADD COLUMN codigo_naab_normalizado VARCHAR(30),
    -- HBA, RP del criador o caravana del campo de origen.
    ADD COLUMN registro                VARCHAR(100),
    ADD COLUMN sexo                    VARCHAR(10) CONSTRAINT chk_individuos_genealogia_sexo
                                           CHECK (sexo IN ('HEMBRA', 'MACHO')),
    ADD COLUMN raza                    VARCHAR(255),
    ADD COLUMN fecha_nacimiento        DATE,
    -- Machos con semen en el campo: entran en el ranking de apareamientos.
    ADD COLUMN disponible_servicio     BOOLEAN NOT NULL DEFAULT FALSE;

CREATE UNIQUE INDEX uq_individuos_genealogia_naab
    ON individuos_genealogia (establecimiento_id, codigo_naab_normalizado)
    WHERE codigo_naab_normalizado IS NOT NULL;
