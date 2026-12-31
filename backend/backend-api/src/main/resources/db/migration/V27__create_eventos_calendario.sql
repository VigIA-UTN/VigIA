-- Calendario compartido: lo que crea un miembro lo ve todo el establecimiento.
-- fecha y hora son locales al establecimiento, sin zona: no se convierten a UTC. hora null = todo el día.
CREATE TABLE eventos_calendario (
    id                 BIGSERIAL PRIMARY KEY,
    establecimiento_id BIGINT NOT NULL REFERENCES establecimientos(id) ON DELETE CASCADE,
    titulo             VARCHAR(120) NOT NULL,
    tipo               VARCHAR(20) NOT NULL CONSTRAINT chk_eventos_calendario_tipo
                           CHECK (tipo IN ('REPRODUCTIVO', 'SANITARIO', 'MANEJO')),
    fecha              DATE NOT NULL,
    hora               TIME,
    lugar              VARCHAR(120),
    -- Si se borra el usuario, el evento sigue siendo del establecimiento.
    creado_por         BIGINT REFERENCES usuarios(id) ON DELETE SET NULL,
    creado_en          TIMESTAMP NOT NULL,
    actualizado_en     TIMESTAMP NOT NULL,
    -- @Version de JPA. También le dice a la sincronización con Google qué copia quedó vieja.
    version            BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX idx_eventos_calendario_establecimiento_fecha ON eventos_calendario (establecimiento_id, fecha);
CREATE INDEX idx_eventos_calendario_creado_por ON eventos_calendario (creado_por);
