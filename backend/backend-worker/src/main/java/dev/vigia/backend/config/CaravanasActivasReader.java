package dev.vigia.backend.config;

import dev.vigia.backend.model.Caravana;
import dev.vigia.backend.repository.CaravanaRepository;

import java.util.Iterator;
import java.util.List;

import org.springframework.batch.item.data.AbstractPaginatedDataItemReader;

/**
 * Lee las caravanas activas por id, de a una página por chunk, pidiendo cada página desde el último id leído
 * ({@code id > :ultimoId}) y no con OFFSET: con el join al animal y su perfil, el OFFSET hacía que Postgres armara y
 * descartara todas las filas anteriores (32 ms por página a las 20.000 caravanas). Así cada página cuesta lo mismo.
 * <p>
 * No guarda estado para reiniciar: cada corrida es una instancia nueva del job (BatchScheduler) y lo ya evaluado no
 * vuelve a estar PENDIENTE, así que una corrida fallida se rehace entera en la siguiente.
 */
class CaravanasActivasReader extends AbstractPaginatedDataItemReader<Caravana> {

    private final CaravanaRepository caravanaRepository;
    private long ultimoId;

    CaravanasActivasReader(CaravanaRepository caravanaRepository, String nombre, int tamanoPagina) {
        this.caravanaRepository = caravanaRepository;
        setName(nombre);
        setPageSize(tamanoPagina);
        setSaveState(false);
    }

    @Override
    protected void doOpen() throws Exception {
        // El bean se reusa entre corridas.
        ultimoId = 0;
        super.doOpen();
    }

    @Override
    protected Iterator<Caravana> doPageRead() {
        List<Caravana> pagina = caravanaRepository.paginaDeActivas(ultimoId, pageSize);
        if (!pagina.isEmpty()) {
            ultimoId = pagina.get(pagina.size() - 1).getId();
        }
        return pagina.iterator();
    }
}
