-- Grafo de pedigrí por establecimiento: un individuo por animal del campo (y, más adelante, registros externos como
-- toros de IA). madre_id/padre_id null = desconocido. Las columnas de los externos las agrega su propia migración.
CREATE TABLE individuos_genealogia (
    id                 BIGSERIAL PRIMARY KEY,
    establecimiento_id BIGINT REFERENCES establecimientos(id) ON DELETE CASCADE,
    madre_id           BIGINT REFERENCES individuos_genealogia(id),
    padre_id           BIGINT REFERENCES individuos_genealogia(id)
);
CREATE INDEX idx_individuos_genealogia_establecimiento ON individuos_genealogia(establecimiento_id);
-- Para listar la descendencia de un individuo.
CREATE INDEX idx_individuos_genealogia_madre ON individuos_genealogia(madre_id);
CREATE INDEX idx_individuos_genealogia_padre ON individuos_genealogia(padre_id);

-- Crea el individuo de un animal; lo usan el backfill y el trigger.
CREATE FUNCTION nuevo_individuo_genealogia(p_establecimiento_id BIGINT) RETURNS BIGINT AS $$
DECLARE
    v_id BIGINT;
BEGIN
    INSERT INTO individuos_genealogia (establecimiento_id) VALUES (p_establecimiento_id) RETURNING id INTO v_id;
    RETURN v_id;
END;
$$ LANGUAGE plpgsql;

ALTER TABLE animales ADD COLUMN individuo_id BIGINT;
UPDATE animales SET individuo_id = nuevo_individuo_genealogia(establecimiento_id);
ALTER TABLE animales
    ALTER COLUMN individuo_id SET NOT NULL,
    ADD CONSTRAINT uq_animales_individuo UNIQUE (individuo_id),
    ADD CONSTRAINT fk_animales_individuo FOREIGN KEY (individuo_id) REFERENCES individuos_genealogia(id);

-- La entidad Animal crea su individuo al darse de alta. Este trigger cubre los INSERT por SQL plano (fixtures de los
-- tests y e2e, datos de demo, loadtest), que no pasan por JPA.
CREATE FUNCTION trg_animales_crear_individuo() RETURNS TRIGGER AS $$
BEGIN
    IF NEW.individuo_id IS NULL THEN
        NEW.individuo_id := nuevo_individuo_genealogia(NEW.establecimiento_id);
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_animales_crear_individuo
    BEFORE INSERT ON animales
    FOR EACH ROW
    EXECUTE FUNCTION trg_animales_crear_individuo();
