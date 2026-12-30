package dev.vigia.backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import javax.sql.DataSource;

import com.fasterxml.jackson.databind.JsonNode;
import dev.vigia.backend.client.GoogleCalendarClient;
import dev.vigia.backend.fixture.EscenarioFixture;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * Calendario compartido: aislamiento entre establecimientos, permisos de edición, fechas sin corrimiento y ediciones
 * simultáneas. El 403 por rol de cada endpoint lo prueba {@link MatrizPermisosIT}.
 */
@DisplayName("Calendario compartido — IT")
class EventosIT extends SeguridadItBase {

    @Autowired
    private DataSource baseDeDatos;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    // ── Aislamiento y membresía ──────────────────────────────────────────────

    @Test
    @DisplayName("Lo que crea un miembro lo ven los demás del establecimiento, y nadie de otro")
    void eventoCompartidoSoloEnSuEstablecimiento() throws Exception {
        crear("camperoA", EST_A, evento("Vacunación", "2026-05-10", "08:30"));

        assertThat(titulos(listar("veterinarioA", EST_A, "2026-05-01", "2026-05-31"))).containsExactly("Vacunación");
        assertThat(titulos(listar("productorB", EST_B, "2026-05-01", "2026-05-31"))).isEmpty();
        // Con acceso a los dos, cada calendario trae solo lo suyo.
        assertThat(titulos(listar("productorAmbos", EST_A, "2026-05-01", "2026-05-31"))).containsExactly("Vacunación");
        assertThat(titulos(listar("productorAmbos", EST_B, "2026-05-01", "2026-05-31"))).isEmpty();
    }

    @Test
    @DisplayName("Un usuario de otro establecimiento recibe 403 en los cuatro endpoints y el evento no cambia")
    void otroEstablecimiento() throws Exception {
        long id = crear("productorA", EST_A, evento("Tacto", "2026-05-10", null)).get("id").asLong();

        assertAccesoDenegado("productorB", id);
    }

    @Test
    @DisplayName("Quien dejó de ser miembro recibe 403 en los cuatro endpoints, aunque haya creado el evento")
    void miembroRemovido() throws Exception {
        long id = crear("camperoA", EST_A, evento("Tacto", "2026-05-10", null)).get("id").asLong();
        jdbcTemplate.update("UPDATE empleado SET activo = 0 WHERE usuario_id = ?", idUsuario(email("camperoA")));

        assertAccesoDenegado("camperoA", id);
    }

    @Test
    @DisplayName("Con el establecimiento desactivado, sus miembros reciben 403 en los cuatro endpoints")
    void establecimientoDesactivado() throws Exception {
        long id = crear("productorA", EST_A, evento("Tacto", "2026-05-10", null)).get("id").asLong();
        jdbcTemplate.update("UPDATE establecimientos SET activo = 0 WHERE nombre = ?", EST_A);

        assertAccesoDenegado("productorA", id);
    }

    private void assertAccesoDenegado(String clave, long eventoId) throws Exception {
        Map<String, Object> cuerpo = edicion("Cambiado", "2026-05-11", 0);
        long eventosAntes = cantidadEventos();
        assertThat(estado(pedirLista(clave, EST_A, "2026-05-01", "2026-05-31"))).isEqualTo(403);
        assertThat(estado(pedir("POST", urlEventos(EST_A), clave, cuerpo))).isEqualTo(403);
        assertThat(estado(pedir("PUT", "/api/v1/eventos/" + eventoId, clave, cuerpo))).isEqualTo(403);
        assertThat(estado(pedir("DELETE", "/api/v1/eventos/" + eventoId, clave, null))).isEqualTo(403);
        assertThat(cantidadEventos()).isEqualTo(eventosAntes);
        assertThat(jdbcTemplate.queryForObject("SELECT titulo FROM eventos_calendario WHERE id = ?", String.class,
                eventoId)).isEqualTo("Tacto");
    }

    // ── Quién edita y borra ──────────────────────────────────────────────────

    @ParameterizedTest(name = "creado por {0}, lo edita {1}: {2}")
    @CsvSource({
            "camperoA, camperoA, true",
            "veterinarioA, veterinarioA, true",
            "camperoA, productorA, true",
            "productorA, productorAmbos, true",
            "camperoA, veterinarioA, false",
            "productorA, camperoA, false"
    })
    @DisplayName("Edita y borra quien lo creó o un productor, y puedeEditar dice lo mismo")
    void permisoDeEdicion(String creador, String editor, boolean puede) throws Exception {
        long id = crear(creador, EST_A, evento("Tacto", "2026-05-10", null)).get("id").asLong();

        assertThat(listar(editor, EST_A, "2026-05-10", "2026-05-10").get(0).get("puedeEditar").asBoolean())
                .isEqualTo(puede);
        assertThat(estado(pedir("PUT", "/api/v1/eventos/" + id, editor, edicion("Otro", "2026-05-10", 0))))
                .isEqualTo(puede ? 200 : 403);
        assertThat(estado(pedir("DELETE", "/api/v1/eventos/" + id, editor, null))).isEqualTo(puede ? 204 : 403);
        assertThat(cantidadEventos()).isEqualTo(puede ? 0 : 1);
    }

    @Test
    @DisplayName("Si se borró al creador, el evento queda y lo edita solo un productor")
    void creadorBorrado() throws Exception {
        crear("camperoA", EST_A, evento("Tacto", "2026-05-10", null));
        jdbcTemplate.update("UPDATE eventos_calendario SET creado_por = NULL");

        assertThat(listar("veterinarioA", EST_A, "2026-05-10", "2026-05-10").get(0).get("puedeEditar").asBoolean())
                .isFalse();
        assertThat(listar("productorA", EST_A, "2026-05-10", "2026-05-10").get(0).get("puedeEditar").asBoolean())
                .isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = { "PUT", "DELETE" })
    @DisplayName("Un evento que no existe da 404 con mensaje")
    void eventoInexistente(String metodo) throws Exception {
        MvcResult resultado = pedir(metodo, "/api/v1/eventos/999999999", "productorA",
                metodo.equals("PUT") ? edicion("Otro", "2026-05-10", 0) : null);

        assertError(resultado, 404, "El evento no existe");
    }

    // ── Fechas, horas y textos ───────────────────────────────────────────────

    @Test
    @DisplayName("Un período que cruza el año trae los días de los dos extremos, sin correr las fechas")
    void periodoQueCruzaElAnio() throws Exception {
        for (String fecha : List.of("2026-12-30", "2026-12-31", "2027-01-01", "2027-01-02")) {
            crear("productorA", EST_A, evento("Evento " + fecha, fecha, "23:59"));
        }

        JsonNode lista = listar("productorA", EST_A, "2026-12-31", "2027-01-01");

        assertThat(lista.findValuesAsText("fecha")).containsExactly("2026-12-31", "2027-01-01");
        assertThat(titulos(lista)).containsExactly("Evento 2026-12-31", "Evento 2027-01-01");
        assertThat(jdbcTemplate.queryForList("SELECT fecha::text FROM eventos_calendario ORDER BY fecha", String.class))
                .containsExactly("2026-12-30", "2026-12-31", "2027-01-01", "2027-01-02");
    }

    @Test
    @DisplayName("La hora vuelve como HH:mm y sin hora es null, en el alta, el listado y la edición")
    void horaDeIdaYVuelta() throws Exception {
        JsonNode conHora = crear("productorA", EST_A, evento("Con hora", "2026-05-10", "08:05"));
        JsonNode sinHora = crear("productorA", EST_A, evento("Todo el día", "2026-05-11", null));

        assertThat(conHora.get("hora").asText()).isEqualTo("08:05");
        assertThat(sinHora.get("hora").isNull()).isTrue();
        JsonNode lista = listar("productorA", EST_A, "2026-05-10", "2026-05-11");
        assertThat(lista.get(0).get("hora").asText()).isEqualTo("08:05");
        assertThat(lista.get(1).get("hora").isNull()).isTrue();

        MvcResult editado = pedir("PUT", "/api/v1/eventos/" + conHora.get("id").asLong(), "productorA",
                edicion("Con hora", "2026-05-10", 0));
        assertThat(leer(editado).get("hora").isNull()).isTrue();
    }

    @Test
    @DisplayName("En cada día van primero los de todo el día, después por hora y, a igual hora, por orden de alta")
    void orden() throws Exception {
        crear("productorA", EST_A, evento("día 2 todo el día", "2026-05-11", null));
        crear("productorA", EST_A, evento("día 1 15:00", "2026-05-10", "15:00"));
        crear("productorA", EST_A, evento("día 1 08:00 a", "2026-05-10", "08:00"));
        crear("productorA", EST_A, evento("día 1 08:00 b", "2026-05-10", "08:00"));
        crear("productorA", EST_A, evento("día 1 todo el día", "2026-05-10", null));

        assertThat(titulos(listar("productorA", EST_A, "2026-05-01", "2026-05-31"))).containsExactly(
                "día 1 todo el día", "día 1 08:00 a", "día 1 08:00 b", "día 1 15:00", "día 2 todo el día");
    }

    @Test
    @DisplayName("Guarda los textos sin espacios sobrantes, y un lugar o una descripción en blanco quedan null")
    void recortaTextos() throws Exception {
        Map<String, Object> cuerpo = evento("  Vacunación  ", "2026-05-10", null);
        cuerpo.put("lugar", "  Manga 2 ");
        cuerpo.put("descripcion", " Traer:\n- vacunas ");
        JsonNode conLugar = crear("productorA", EST_A, cuerpo);
        cuerpo.put("lugar", "   ");
        cuerpo.put("descripcion", " \n ");
        JsonNode sinLugar = crear("productorA", EST_A, cuerpo);

        assertThat(conLugar.get("titulo").asText()).isEqualTo("Vacunación");
        assertThat(conLugar.get("lugar").asText()).isEqualTo("Manga 2");
        assertThat(conLugar.get("descripcion").asText()).isEqualTo("Traer:\n- vacunas");
        assertThat(sinLugar.get("lugar").isNull()).isTrue();
        assertThat(sinLugar.get("descripcion").isNull()).isTrue();
    }

    // ── Ediciones simultáneas ────────────────────────────────────────────────

    @Test
    @DisplayName("Editar devuelve la versión nueva; con la vieja da 409 y no pisa el cambio del otro")
    void versionVieja() throws Exception {
        JsonNode creado = crear("productorA", EST_A, evento("Tacto", "2026-05-10", null));
        String url = "/api/v1/eventos/" + creado.get("id").asLong();
        long version = creado.get("version").asLong();

        JsonNode editado = leer(pedir("PUT", url, "productorA", edicion("Primero", "2026-05-10", version)));
        MvcResult viejo = pedir("PUT", url, "productorAmbos", edicion("Segundo", "2026-05-10", version));

        assertError(viejo, 409, "Otra persona modificó");
        assertThat(titulos(listar("productorA", EST_A, "2026-05-10", "2026-05-10"))).containsExactly("Primero");
        assertThat(estado(pedir("PUT", url, "productorAmbos",
                edicion("Segundo", "2026-05-10", editado.get("version").asLong())))).isEqualTo(200);
    }

    @ParameterizedTest(name = "{0} mientras otro hace {1}")
    @CsvSource(delimiter = '|', value = {
            "PUT    | UPDATE eventos_calendario SET titulo = 'Del otro', version = version + 1",
            "PUT    | DELETE FROM eventos_calendario",
            "DELETE | UPDATE eventos_calendario SET titulo = 'Del otro', version = version + 1",
            "DELETE | DELETE FROM eventos_calendario"
    })
    @DisplayName("Un cambio que otro confirma en medio del pedido da 409, no 500")
    void cambioSimultaneo(String metodo, String cambioDelOtro) throws Exception {
        long id = crear("productorA", EST_A, evento("Tacto", "2026-05-10", null)).get("id").asLong();
        MockHttpServletRequestBuilder request = request(metodo, "/api/v1/eventos/" + id, "productorA",
                metodo.equals("PUT") ? edicion("Mío", "2026-05-10", 0) : null);

        try (Connection otro = baseDeDatos.getConnection(); Statement st = otro.createStatement()) {
            otro.setAutoCommit(false);
            CompletableFuture<MvcResult> pedido;
            try {
                // El otro ya cambió la fila pero no confirmó: el pedido lee la versión anterior y se frena al escribir.
                st.execute(cambioDelOtro);
                pedido = CompletableFuture.supplyAsync(() -> {
                    try {
                        return mockMvc.perform(request).andReturn();
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                });
                await().atMost(Duration.ofSeconds(20)).until(() -> jdbcTemplate.queryForObject("SELECT count(*) "
                        + "FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND query ILIKE '%eventos_calendario%'",
                        Integer.class) > 0);
                otro.commit();
            } finally {
                otro.rollback();
                otro.setAutoCommit(true);
            }
            assertError(pedido.join(), 409, "Otra persona modificó o borró");
        }
    }

    // ── Datos inválidos ──────────────────────────────────────────────────────

    static Stream<Arguments> cuerposInvalidos() {
        return Stream.of(
                Arguments.of("titulo", "   ", "El título es obligatorio"),
                Arguments.of("titulo", "x".repeat(121), "El título admite hasta 120 caracteres"),
                Arguments.of("lugar", "x".repeat(121), "El lugar admite hasta 120 caracteres"),
                Arguments.of("descripcion", "x".repeat(1001), "La descripción admite hasta 1000 caracteres"),
                Arguments.of("fecha", null, "La fecha es obligatoria"),
                Arguments.of("tipo", null, "El tipo es obligatorio"),
                Arguments.of("tipo", "OTRO", "formato inválido"),
                Arguments.of("fecha", "2026-02-30", "formato inválido"),
                Arguments.of("fecha", "1999-12-31", "entre los años 2000 y 2099"),
                Arguments.of("fecha", "2100-01-01", "entre los años 2000 y 2099"),
                Arguments.of("fecha", "+999999999-12-31", "entre los años 2000 y 2099"),
                Arguments.of("hora", "25:00", "formato inválido"));
    }

    @ParameterizedTest(name = "{0} = {1}")
    @MethodSource("cuerposInvalidos")
    @DisplayName("Un dato inválido da 400 con un mensaje para mostrar, en el alta y en la edición")
    void cuerpoInvalido(String campo, String valor, String mensaje) throws Exception {
        long id = crear("productorA", EST_A, evento("Tacto", "2026-05-10", null)).get("id").asLong();
        Map<String, Object> cuerpo = edicion("Válido", "2026-05-10", 0);
        cuerpo.put(campo, valor);

        assertError(pedir("POST", urlEventos(EST_A), "productorA", cuerpo), 400, mensaje);
        assertError(pedir("PUT", "/api/v1/eventos/" + id, "productorA", cuerpo), 400, mensaje);
        assertThat(cantidadEventos()).isEqualTo(1);
    }

    @Test
    @DisplayName("Editar sin la versión da 400")
    void edicionSinVersion() throws Exception {
        long id = crear("productorA", EST_A, evento("Tacto", "2026-05-10", null)).get("id").asLong();

        assertError(pedir("PUT", "/api/v1/eventos/" + id, "productorA", evento("Otro", "2026-05-10", null)), 400,
                "Falta la versión");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "hasta=2026-05-31, formato inválido",
            "desde=2026-05-01, formato inválido",
            "desde=ayer&hasta=2026-05-31, formato inválido",
            "desde=2026-05-02&hasta=2026-05-01, no puede ser posterior",
            "desde=2026-01-01&hasta=2027-01-02, hasta 366 días",
            "desde=-999999999-01-01&hasta=-999999999-01-01, entre los años 1999 y 2100",
            "desde=2101-01-01&hasta=2101-01-31, entre los años 1999 y 2100"
    })
    @DisplayName("Un período inválido da 400 con mensaje")
    void periodoInvalido(String parametros, String mensaje) throws Exception {
        assertError(pedir("GET", urlEventos(EST_A) + "?" + parametros, "productorA", null), 400, mensaje);
    }

    @Test
    @DisplayName("Un período de 366 días, extremos incluidos, es válido")
    void periodoMaximo() throws Exception {
        assertThat(estado(pedirLista("productorA", EST_A, "2026-01-01", "2027-01-01"))).isEqualTo(200);
    }

    @Test
    @DisplayName("Los eventos van del 2000 al 2099, y las semanas de esos dos meses del calendario se pueden pedir")
    void aniosExtremos() throws Exception {
        crear("productorA", EST_A, evento("Primero", "2000-01-01", null));
        crear("productorA", EST_A, evento("Último", "2099-12-31", null));

        assertThat(titulos(listar("productorA", EST_A, "1999-12-27", "2000-02-06"))).containsExactly("Primero");
        assertThat(titulos(listar("productorA", EST_A, "2099-11-30", "2100-01-03"))).containsExactly("Último");
    }

    @Test
    @DisplayName("Con 1000 eventos de hoy en adelante no entra otro, ni creándolo ni pasando uno viejo a futuro")
    void topeDeEventosProximos() throws Exception {
        LocalDate hoy = LocalDate.now(GoogleCalendarClient.ZONA);
        String ayer = hoy.minusDays(1).toString();
        long viejo = crear("productorA", EST_A, evento("Viejo", ayer, null)).get("id").asLong();
        jdbcTemplate.update("""
                INSERT INTO eventos_calendario (establecimiento_id, titulo, tipo, fecha, creado_en, actualizado_en)
                SELECT ?, 'Evento', 'MANEJO', ?::date + g % 300, now(), now() FROM generate_series(1, 999) g
                """, idEstablecimiento(EST_A), hoy);
        // El de ayer no cuenta: este es el número 1000.
        long deHoy = crear("camperoA", EST_A, evento("Tacto", hoy.toString(), null)).get("id").asLong();

        assertError(pedir("POST", urlEventos(EST_A), "camperoA", evento("Otro", hoy.toString(), null)), 400,
                "ya tiene 1000 eventos");
        assertError(pedir("PUT", "/api/v1/eventos/" + viejo, "productorA", edicion("Viejo", hoy.toString(), 0)), 400,
                "ya tiene 1000 eventos");

        // Lo que no suma sigue andando: corregir uno viejo, mover uno que ya contaba y otro establecimiento.
        assertThat(estado(pedir("PUT", "/api/v1/eventos/" + viejo, "productorA", edicion("Corregido", ayer, 0))))
                .isEqualTo(200);
        assertThat(estado(pedir("PUT", "/api/v1/eventos/" + deHoy, "productorA",
                edicion("Tacto", hoy.plusDays(5).toString(), 0)))).isEqualTo(200);
        crear("productorB", EST_B, evento("Otro", hoy.toString(), null));
    }

    // ── Consultas y limpieza ─────────────────────────────────────────────────

    @Test
    @DisplayName("El listado hace las mismas consultas con 1 y con 200 eventos")
    void consultasDelListado() throws Exception {
        insertarEventos(1);
        long conUno = consultasDelListado(1);
        insertarEventos(199);
        long conDoscientos = consultasDelListado(200);

        assertThat(conUno).isPositive();
        assertThat(conDoscientos).isEqualTo(conUno);
    }

    private long consultasDelListado(int esperados) throws Exception {
        MockHttpServletRequestBuilder request = request("GET",
                urlEventos(EST_A) + "?desde=2026-01-01&hasta=2026-12-31", "veterinarioA", null);
        Statistics estadisticas = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        estadisticas.setStatisticsEnabled(true);
        estadisticas.clear();
        try {
            assertThat(leer(mockMvc.perform(request).andReturn())).hasSize(esperados);
            return estadisticas.getPrepareStatementCount();
        } finally {
            estadisticas.setStatisticsEnabled(false);
        }
    }

    /** Eventos en Fixture A creados por otros: los propios no delatarían una consulta por creador, ya está cargado. */
    private void insertarEventos(int cantidad) {
        jdbcTemplate.update("""
                INSERT INTO eventos_calendario (establecimiento_id, titulo, tipo, fecha, creado_por, creado_en,
                                                actualizado_en)
                SELECT ?, 'Evento ' || g, 'MANEJO', date '2026-01-01' + g,
                       CASE g % 2 WHEN 0 THEN ?::bigint ELSE ?::bigint END, now(), now()
                FROM generate_series(1, ?) g
                """, idEstablecimiento(EST_A), idUsuario(email("camperoA")), idUsuario(email("productorA")), cantidad);
    }

    @Test
    @DisplayName("limpiar.sql borra el escenario aunque tenga eventos")
    void limpiarConEventos() throws Exception {
        crear("camperoA", EST_A, evento("Tacto", "2026-05-10", null));

        EscenarioFixture.cargar(baseDeDatos);

        assertThat(cantidadEventos()).isZero();
    }

    // ── Apoyo ────────────────────────────────────────────────────────────────

    private static Map<String, Object> evento(String titulo, String fecha, String hora) {
        Map<String, Object> cuerpo = new HashMap<>();
        cuerpo.put("titulo", titulo);
        cuerpo.put("fecha", fecha);
        cuerpo.put("hora", hora);
        cuerpo.put("tipo", "SANITARIO");
        cuerpo.put("lugar", null);
        return cuerpo;
    }

    private static Map<String, Object> edicion(String titulo, String fecha, long version) {
        Map<String, Object> cuerpo = evento(titulo, fecha, null);
        cuerpo.put("version", version);
        return cuerpo;
    }

    private String urlEventos(String establecimiento) {
        return "/api/v1/establecimientos/" + idEstablecimiento(establecimiento) + "/eventos";
    }

    private MockHttpServletRequestBuilder request(String metodo, String url, String clave, Object cuerpo)
            throws Exception {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(HttpMethod.valueOf(metodo), url)
                .header("Authorization", bearer(clave));
        return cuerpo == null ? request : request.contentType(MediaType.APPLICATION_JSON).content(json(cuerpo));
    }

    private MvcResult pedir(String metodo, String url, String clave, Object cuerpo) throws Exception {
        return mockMvc.perform(request(metodo, url, clave, cuerpo)).andReturn();
    }

    private MvcResult pedirLista(String clave, String establecimiento, String desde, String hasta) throws Exception {
        return pedir("GET", urlEventos(establecimiento) + "?desde=" + desde + "&hasta=" + hasta, clave, null);
    }

    private JsonNode listar(String clave, String establecimiento, String desde, String hasta) throws Exception {
        MvcResult resultado = pedirLista(clave, establecimiento, desde, hasta);
        assertThat(estado(resultado)).isEqualTo(200);
        return leer(resultado);
    }

    private JsonNode crear(String clave, String establecimiento, Map<String, Object> cuerpo) throws Exception {
        MvcResult resultado = pedir("POST", urlEventos(establecimiento), clave, cuerpo);
        assertThat(estado(resultado)).as(resultado.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .isEqualTo(201);
        return leer(resultado);
    }

    private static int estado(MvcResult resultado) {
        return resultado.getResponse().getStatus();
    }

    private void assertError(MvcResult resultado, int estado, String mensaje) throws Exception {
        assertThat(estado(resultado)).isEqualTo(estado);
        assertThat(leer(resultado).path("message").asText()).contains(mensaje);
    }

    private static List<String> titulos(JsonNode lista) {
        return lista.findValuesAsText("titulo");
    }

    private long cantidadEventos() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM eventos_calendario", Long.class);
    }
}
