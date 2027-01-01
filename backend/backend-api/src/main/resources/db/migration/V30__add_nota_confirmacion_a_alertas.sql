-- La nota que se escribe al confirmar una alerta se perdía: solo se guardaba la de un descarte (motivo_descarte).
ALTER TABLE alertas ADD COLUMN nota_confirmacion VARCHAR(255);

-- Mismo bloqueo que V16, ahora también para la nota: es parte de la resolución.
CREATE OR REPLACE FUNCTION trg_bloquear_cambio_resolucion_alerta()
RETURNS TRIGGER AS $$
BEGIN
    IF current_setting('vigia.bypass_immutable_triggers', true) = 'true' THEN
        RETURN NEW;
    END IF;

    IF OLD.estado IN ('CONFIRMADA', 'DESCARTADA') AND (
           NEW.estado                  IS DISTINCT FROM OLD.estado
        OR NEW.usuario_confirmacion_id IS DISTINCT FROM OLD.usuario_confirmacion_id
        OR NEW.ts_confirmacion         IS DISTINCT FROM OLD.ts_confirmacion
        OR NEW.motivo_descarte         IS DISTINCT FROM OLD.motivo_descarte
        OR NEW.nota_confirmacion       IS DISTINCT FROM OLD.nota_confirmacion
        OR NEW.confianza_modelo        IS DISTINCT FROM OLD.confianza_modelo
        OR NEW.serie_comparativa_json  IS DISTINCT FROM OLD.serie_comparativa_json
    ) THEN
        RAISE EXCEPTION 'Acción prohibida: no se permite modificar la resolución de la alerta % (estado %)',
            OLD.id, OLD.estado;
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
