package dev.vigia.backend.repository;

import dev.vigia.backend.model.Caravana;
import dev.vigia.backend.model.EstadoSensor;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CaravanaRepository extends JpaRepository<Caravana, Long> {
    /**
     * El reader de los jobs de celo y salud: una página desde el último id leído, sin OFFSET ni count. El animal y su
     * perfil van en el join porque, del lado mappedBy de un OneToOne, Hibernate los carga igual con una consulta por
     * caravana. Los ids de la página salen de una subconsulta con su propio límite: con el límite afuera, Postgres
     * elige un merge join que recorre los animales desde el principio, y la página cuesta más cuanto más adelante está
     * (ver tasks/plan-rendimiento-salud.md, Tasks 9 y 11b).
     */
    @Query("""
            select c from Caravana c
            left join fetch c.animal a
            left join fetch a.perfilReferencia
            where c.id in (select c2.id from Caravana c2
                           where c2.activo = true and c2.id > :ultimoId
                           order by c2.id limit :tamano)
            order by c.id""")
    List<Caravana> paginaDeActivas(long ultimoId, int tamano);

    Optional<Caravana> findByCodigo(String codigo);

    Optional<Caravana> findByDevEui(String devEui);

    List<Caravana> findAllByAnimalEstablecimientoId(Long establecimientoId);

    List<Caravana> findAllByEstablecimientoId(Long establecimientoId);

    List<Caravana> findAllByEstablecimientoIdAndEstadoSensor(Long establecimientoId, EstadoSensor estadoSensor);

    List<Caravana> findAllByEstablecimientoIdAndEstadoSensorAndCodigoContainingIgnoreCase(
            Long establecimientoId, EstadoSensor estadoSensor, String codigo);

    List<Caravana> findAllByEstablecimientoIdAndCodigoContainingIgnoreCase(Long establecimientoId, String codigo);

    List<Caravana> findAllByEstadoSensor(EstadoSensor estadoSensor);

    List<Caravana> findAllByEstadoSensorAndCodigoContainingIgnoreCase(EstadoSensor estadoSensor, String codigo);

    List<Caravana> findAllByCodigoContainingIgnoreCase(String codigo);
}
