-- Conexión de cada usuario con su Google Calendar y qué hay copiado ahí. Borrar la conexión borra lo que cuelga de ella.
CREATE TABLE google_conexiones (
    usuario_id            BIGINT PRIMARY KEY REFERENCES usuarios(id) ON DELETE CASCADE,
    google_email          VARCHAR(320) NOT NULL,
    -- AES-GCM con GOOGLE_TOKEN_KEY, en base64. Null cuando Google ya no lo acepta.
    refresh_token_cifrado VARCHAR(2048),
    estado                VARCHAR(20) NOT NULL CONSTRAINT chk_google_conexiones_estado
                              CHECK (estado IN ('CONECTADA', 'RECONECTAR')),
    envio_activo          BOOLEAN NOT NULL,
    -- permitida: lo que el usuario autorizó en Google. activa: lo que eligió ver en VigIA.
    lectura_permitida     BOOLEAN NOT NULL,
    lectura_activa        BOOLEAN NOT NULL,
    -- Reintentos de la sincronización.
    intentos              INTEGER NOT NULL DEFAULT 0,
    proximo_intento       TIMESTAMP,
    CONSTRAINT chk_google_conexiones_token CHECK ((estado = 'CONECTADA') = (refresh_token_cifrado IS NOT NULL)),
    CONSTRAINT chk_google_conexiones_lectura CHECK (lectura_permitida OR NOT lectura_activa)
);

-- El calendario "VigIA · {establecimiento}" que se creó en la cuenta de Google del usuario.
CREATE TABLE google_calendarios (
    usuario_id         BIGINT NOT NULL REFERENCES google_conexiones(usuario_id) ON DELETE CASCADE,
    establecimiento_id BIGINT NOT NULL REFERENCES establecimientos(id) ON DELETE CASCADE,
    google_calendar_id VARCHAR(255) NOT NULL,
    PRIMARY KEY (usuario_id, establecimiento_id)
);
CREATE INDEX idx_google_calendarios_establecimiento ON google_calendarios (establecimiento_id);

-- Los eventos copiados en esos calendarios.
CREATE TABLE google_eventos (
    usuario_id         BIGINT NOT NULL,
    -- Sin clave foránea a propósito: una fila cuyo evento ya no existe avisa que falta borrar la copia en Google.
    evento_id          BIGINT NOT NULL,
    establecimiento_id BIGINT NOT NULL,
    version_enviada    BIGINT NOT NULL,
    PRIMARY KEY (usuario_id, evento_id),
    FOREIGN KEY (usuario_id, establecimiento_id) REFERENCES google_calendarios ON DELETE CASCADE
);
