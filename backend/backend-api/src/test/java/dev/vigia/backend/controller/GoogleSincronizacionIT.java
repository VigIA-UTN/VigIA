package dev.vigia.backend.controller;

import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.vigia.backend.client.GoogleCalendarClient;
import dev.vigia.backend.fixture.GoogleFalso;
import dev.vigia.backend.fixture.GoogleFalso.Calendario;
import dev.vigia.backend.fixture.GoogleFalso.Pedido;
import dev.vigia.backend.fixture.GoogleFalso.Respuesta;
import dev.vigia.backend.service.GoogleSincronizacionService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Copia de los eventos de VigIA al Google Calendar de cada usuario, contra un Google simulado: se mira qué quedó en cada
 * cuenta. La cuenta de Google de cada usuario se llama como su clave del escenario. Cada test corre la sincronización a
 * mano; el reloj se adelanta corriendo para atrás la espera guardada.
 */
@DisplayName("Google Calendar: copia de los eventos — IT")
@ExtendWith(OutputCaptureExtension.class)
class GoogleSincronizacionIT extends GoogleItBase {

    private static final LocalDate HOY = LocalDate.now(GoogleCalendarClient.ZONA);
    private static final LocalDate MANIANA = HOY.plusDays(1);

    @Autowired
    private GoogleSincronizacionService sincronizacion;

    @Autowired
    private LoggingSystem logs;

    // ── Qué se copia ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("Al conectar copia los eventos de hoy en adelante, y la corrida siguiente no le manda nada a Google")
    void primeraConexion() throws Exception {
        crear("productorA", EST_A, "Ayer", HOY.minusDays(1), null, null);
        crear("productorA", EST_A, "Hoy", HOY, null, null);
        crear("productorA", EST_A, "Vacunación", MANIANA, "08:30", "Manga");
        sincronizacion.sincronizar();
        assertThat(GOOGLE.pedidos()).as("sin nadie conectado").isEmpty();

        conectar("camperoA", "camperoA");
        sincronizacion.sincronizar();

        assertThat(GOOGLE.calendarios("camperoA")).singleElement().satisfies(calendario -> {
            assertThat(calendario.nombre()).isEqualTo("VigIA · Fixture A");
            assertThat(calendario.zona()).isEqualTo("America/Argentina/Buenos_Aires");
        });
        assertThat(agenda("camperoA")).containsExactly(
                "Hoy, " + HOY + " a " + MANIANA,
                "Vacunación, " + MANIANA + "T08:30:00 a " + MANIANA + "T09:30:00, Manga");
        assertNadaPendiente();
    }

    @ParameterizedTest(name = "{0} {1}: {2} a {3}")
    @CsvSource({
            "12-31,      , 12-31,          01-01",
            "12-31, 23:30, 12-31T23:30:00, 01-01T00:30:00",
            "12-30, 23:00, 12-30T23:00:00, 12-31T00:00:00",
            "02-28,      , 02-28,          03-01",
            "07-09, 00:00, 07-09T00:00:00, 07-09T01:00:00"
    })
    @DisplayName("Con hora dura una hora, sin hora todo el día, también al cruzar la medianoche, el mes y el año")
    void inicioYFin(String fecha, String hora, String inicio, String fin) throws Exception {
        int anio = HOY.getYear() + 1;
        // El 28 de febrero solo pasa a marzo en un año no bisiesto.
        anio += LocalDate.of(anio, 1, 1).isLeapYear() ? 1 : 0;
        conectar("camperoA", "camperoA");
        crear("camperoA", EST_A, "Tacto", LocalDate.parse(anio + "-" + fecha), hora, null);

        sincronizacion.sincronizar();

        assertThat(agenda("camperoA")).containsExactly("Tacto, " + anio + "-" + inicio + " a "
                + (fecha.startsWith("12-31") ? anio + 1 : anio) + "-" + fin);
        if (hora != null) {
            assertThat(evento("camperoA").at("/start/timeZone").asText()).isEqualTo("America/Argentina/Buenos_Aires");
            assertThat(evento("camperoA").at("/end/timeZone").asText()).isEqualTo("America/Argentina/Buenos_Aires");
        }
    }

    @Test
    @DisplayName("Editar cambia la copia, y lo que se vacía se borra en Google")
    void editar() throws Exception {
        conectar("camperoA", "camperoA");
        JsonNode evento = crear("camperoA", EST_A, "Vacunación", MANIANA, "08:30", "Manga");
        sincronizacion.sincronizar();

        evento = editar("productorA", evento, "Aftosa", MANIANA, null, null);
        sincronizacion.sincronizar();
        assertThat(agenda("camperoA")).containsExactly("Aftosa, " + MANIANA + " a " + MANIANA.plusDays(1));
        assertThat(evento("camperoA").path("start").has("dateTime")).isFalse();
        assertThat(evento("camperoA").has("location")).isFalse();

        // Un evento ya copiado se sigue actualizando aunque pase a una fecha anterior.
        editar("productorA", evento, "Aftosa", HOY.minusDays(3), "10:00", "Corral");
        sincronizacion.sincronizar();
        assertThat(agenda("camperoA")).containsExactly(
                "Aftosa, " + HOY.minusDays(3) + "T10:00:00 a " + HOY.minusDays(3) + "T11:00:00, Corral");
        assertNadaPendiente();
    }

    @Test
    @DisplayName("Borrar un evento borra su copia y no toca las demás")
    void borrar() throws Exception {
        conectar("camperoA", "camperoA");
        JsonNode evento = crear("camperoA", EST_A, "Vacunación", MANIANA, null, null);
        crear("camperoA", EST_A, "Tacto", MANIANA, null, null);
        sincronizacion.sincronizar();

        borrar("camperoA", evento);
        sincronizacion.sincronizar();

        assertThat(titulos("camperoA")).containsExactly("Tacto");
        assertNadaPendiente();
    }

    @Test
    @DisplayName("Un calendario por establecimiento, y nadie recibe eventos de uno ajeno")
    void aislamiento() throws Exception {
        for (String clave : List.of("camperoA", "productorB", "productorAmbos")) {
            conectar(clave, clave);
        }
        crear("productorA", EST_A, "Solo de A", MANIANA, null, null);
        crear("productorB", EST_B, "Solo de B", MANIANA, null, null);

        sincronizacion.sincronizar();

        assertThat(titulosPorCalendario("camperoA")).isEqualTo(Map.of("VigIA · Fixture A", List.of("Solo de A")));
        assertThat(titulosPorCalendario("productorB")).isEqualTo(Map.of("VigIA · Fixture B", List.of("Solo de B")));
        assertThat(titulosPorCalendario("productorAmbos")).isEqualTo(Map.of(
                "VigIA · Fixture A", List.of("Solo de A"), "VigIA · Fixture B", List.of("Solo de B")));
        assertNadaPendiente();
    }

    @Test
    @DisplayName("Más de 50 eventos se terminan de copiar en varias corridas seguidas, los más próximos primero")
    void muchosEventos() throws Exception {
        conectar("camperoA", "camperoA");
        for (int dia = 120; dia >= 1; dia--) {
            crear("camperoA", EST_A, "Evento " + dia, HOY.plusDays(dia), null, null);
        }

        sincronizacion.sincronizar();
        assertThat(titulos("camperoA")).containsExactlyInAnyOrderElementsOf(
                IntStream.rangeClosed(1, 50).mapToObj(dia -> "Evento " + dia).toList());
        assertThat(GOOGLE.pedidos()).hasSizeLessThan(60);

        sincronizacion.sincronizar();
        sincronizacion.sincronizar();
        assertThat(titulos("camperoA")).hasSize(120).doesNotHaveDuplicates();
        assertNadaPendiente();
    }

    // ── Cortes a la mitad ────────────────────────────────────────────────────

    @Test
    @DisplayName("Si se corta después de crear el evento y antes de anotarlo, queda uno solo y con la última edición")
    void corteDespuesDelAlta() throws Exception {
        conectar("camperoA", "camperoA");
        JsonNode evento = crear("camperoA", EST_A, "Vacunación", MANIANA, null, null);
        GOOGLE.perderRespuesta(GoogleSincronizacionIT::esAltaDeEvento);
        sincronizacion.sincronizar();
        assertThat(titulos("camperoA")).containsExactly("Vacunación");

        GOOGLE.andar();
        editar("camperoA", evento, "Aftosa", MANIANA, null, null);
        pasan(Duration.ofHours(1));
        sincronizacion.sincronizar();

        assertThat(titulos("camperoA")).containsExactly("Aftosa");
        assertNadaPendiente();
    }

    /** Límite conocido: con el permiso que se pide no se pueden listar los calendarios para encontrar el primero. */
    @Test
    @DisplayName("Si se corta después de crear el calendario y antes de anotarlo, queda uno de más, vacío")
    void corteDespuesDelCalendario() throws Exception {
        conectar("camperoA", "camperoA");
        crear("camperoA", EST_A, "Vacunación", MANIANA, null, null);
        GOOGLE.perderRespuesta(GoogleSincronizacionIT::esAltaDeCalendario);
        sincronizacion.sincronizar();

        GOOGLE.andar();
        pasan(Duration.ofHours(1));
        sincronizacion.sincronizar();

        assertThat(GOOGLE.calendarios("camperoA")).hasSize(2);
        assertThat(titulos("camperoA")).containsExactly("Vacunación");
        assertNadaPendiente();
    }

    @Test
    @DisplayName("Mientras una réplica atiende a un usuario, otra no lo toca, y atiende a los demás")
    void dosReplicas() throws Exception {
        conectar("camperoA", "camperoA");
        conectar("veterinarioA", "veterinarioA");
        crear("camperoA", EST_A, "Vacunación", MANIANA, null, null);
        crear("camperoA", EST_A, "Tacto", MANIANA, null, null);
        List<Pedido> deLaOtra = new ArrayList<>();
        enElPrimero(GoogleSincronizacionIT::esAltaDeEvento, () -> {
            int antes = GOOGLE.pedidos().size();
            sincronizacion.sincronizar();
            deLaOtra.addAll(GOOGLE.pedidos().subList(antes, GOOGLE.pedidos().size()));
            return null;
        });

        sincronizacion.sincronizar();

        assertThat(deLaOtra).filteredOn(p -> p.authorization() != null).extracting(Pedido::authorization)
                .isNotEmpty().containsOnly(otra(GOOGLE.pedidos()));
        for (String clave : List.of("camperoA", "veterinarioA")) {
            assertThat(titulos(clave)).containsExactly("Tacto", "Vacunación");
            assertThat(GOOGLE.calendarios(clave)).hasSize(1);
        }
        assertThat(GOOGLE.pedidos()).filteredOn(GoogleSincronizacionIT::esAltaDeEvento).hasSize(4);
        assertNadaPendiente();
    }

    /** La cuenta que no es la del primer pedido. */
    private static String otra(List<Pedido> pedidos) {
        String primera = pedidos.stream().map(Pedido::authorization).filter(a -> a != null && !a.isEmpty()).findFirst()
                .orElseThrow();
        return primera.equals("Bearer access-camperoA") ? "Bearer access-veterinarioA" : "Bearer access-camperoA";
    }

    @Test
    @DisplayName("Ocho corridas a la vez crean cada calendario y cada evento una sola vez")
    void corridasSimultaneas() throws Exception {
        List<String> claves = List.of("camperoA", "veterinarioA", "productorA", "productorAmbos");
        for (String clave : claves) {
            conectar(clave, clave);
        }
        for (int i = 0; i < 5; i++) {
            crear("productorA", EST_A, "Evento " + i, MANIANA, null, null);
        }

        CompletableFuture.allOf(IntStream.range(0, 8)
                .mapToObj(i -> CompletableFuture.runAsync(sincronizacion::sincronizar))
                .toArray(CompletableFuture[]::new)).join();
        // Con varias corridas a la vez, una puede usar la base mientras otra espera a Google.
        conexionesDuranteGoogle.set(0);

        assertThat(GOOGLE.pedidos()).filteredOn(GoogleSincronizacionIT::esAltaDeCalendario).hasSize(claves.size());
        assertThat(GOOGLE.pedidos()).filteredOn(GoogleSincronizacionIT::esAltaDeEvento).hasSize(5 * claves.size());
        assertThat(claves).allSatisfy(clave -> assertThat(titulos(clave)).hasSize(5));
        assertNadaPendiente();
    }

    @Test
    @DisplayName("Si una réplica muere atendiendo a un usuario, otra lo toma a los dos minutos")
    void turnoVencido() throws Exception {
        conectar("camperoA", "camperoA");
        crear("camperoA", EST_A, "Vacunación", MANIANA, null, null);
        crear("camperoA", EST_A, "Tacto", MANIANA, null, null);
        List<Integer> pedidosDeLaOtra = new ArrayList<>();
        // La primera no muere: contesta tarde, cuando otra ya terminó. Es el caso más difícil.
        enElPrimero(GoogleSincronizacionIT::esAltaDeEvento, () -> {
            for (Duration tiempo : List.of(Duration.ofSeconds(110), Duration.ofSeconds(11))) {
                pasan(tiempo);
                int antes = GOOGLE.pedidos().size();
                sincronizacion.sincronizar();
                pedidosDeLaOtra.add(GOOGLE.pedidos().size() - antes);
            }
            return null;
        });

        sincronizacion.sincronizar();

        assertThat(pedidosDeLaOtra.get(0)).as("antes de los dos minutos").isZero();
        assertThat(pedidosDeLaOtra.get(1)).as("después").isPositive();
        assertThat(GOOGLE.calendarios("camperoA")).hasSize(1);
        assertThat(titulos("camperoA")).containsExactly("Tacto", "Vacunación");
        assertNadaPendiente();
    }

    // ── Fallas de Google ─────────────────────────────────────────────────────

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({ "429, rateLimitExceeded", "403, userRateLimitExceeded", "403, accessNotConfigured",
            "500, backendError", "503, ", "401, authError", "0, sin respuesta" })
    @DisplayName("Una falla pasajera frena solo a ese usuario, que espera y después sigue sin perder nada")
    void fallaPasajera(int status, String motivo) throws Exception {
        conectar("camperoA", "camperoA");
        conectar("veterinarioA", "veterinarioA");
        crear("camperoA", EST_A, "Vacunación", MANIANA, null, null);
        crear("camperoA", EST_A, "Tacto", MANIANA, null, null);
        GOOGLE.interceptar(p -> status == 0 || !esAltaDeEvento(p) || !esDe("camperoA", p) ? null
                : motivo == null ? new Respuesta(status, "<html>") : GoogleFalso.error(status, motivo));
        GOOGLE.perderRespuesta(p -> status == 0 && esAltaDeEvento(p) && esDe("camperoA", p));

        sincronizacion.sincronizar();
        assertThat(GOOGLE.pedidos()).filteredOn(p -> esAltaDeEvento(p) && esDe("camperoA", p))
                .as("con 401 prueba una vez más, con otro token").hasSize(status == 401 ? 2 : 1);
        assertThat(titulos("veterinarioA")).containsExactly("Tacto", "Vacunación");

        GOOGLE.andar();
        assertNadaPendiente();
        pasan(Duration.ofHours(1));
        sincronizacion.sincronizar();
        assertThat(titulos("camperoA")).containsExactly("Tacto", "Vacunación");
        assertConectado("camperoA");
        assertNadaPendiente();
    }

    @Test
    @DisplayName("La espera se duplica con cada falla, de un minuto hasta una hora, y un éxito la vuelve a empezar")
    void esperaCreciente() throws Exception {
        conectar("camperoA", "camperoA");
        crear("camperoA", EST_A, "Vacunación", MANIANA, null, null);
        GOOGLE.caer();
        sincronizacion.sincronizar();
        for (int minutos : new int[] { 1, 2, 4, 8, 16, 32, 60, 60 }) {
            assertEspera(minutos);
        }

        GOOGLE.andar();
        pasan(Duration.ofHours(1));
        sincronizacion.sincronizar();
        assertThat(titulos("camperoA")).containsExactly("Vacunación");

        crear("camperoA", EST_A, "Tacto", MANIANA, null, null);
        GOOGLE.caer();
        sincronizacion.sincronizar();
        assertEspera(1);
    }

    /** Vuelve a probar entre la mitad y el total de esos minutos. */
    private void assertEspera(int minutos) {
        int antes = GOOGLE.pedidos().size();
        pasan(Duration.ofSeconds(30L * minutos - 5));
        sincronizacion.sincronizar();
        assertThat(GOOGLE.pedidos()).as("antes de %d minutos / 2", minutos).hasSize(antes);
        pasan(Duration.ofSeconds(30L * minutos + 5));
        sincronizacion.sincronizar();
        assertThat(GOOGLE.pedidos()).as("a los %d minutos", minutos).hasSizeGreaterThan(antes);
    }

    @Test
    @DisplayName("Un evento que Google rechaza no traba a los demás, y se vuelve a probar cuando alguien lo edita")
    void eventoRechazado() throws Exception {
        conectar("camperoA", "camperoA");
        JsonNode malo = crear("camperoA", EST_A, "Malo", HOY, null, null);
        crear("camperoA", EST_A, "Bueno", MANIANA, null, null);
        GOOGLE.interceptar(p -> p.json() != null && p.json().path("summary").asText().equals("Malo")
                ? GoogleFalso.error(400, "invalid") : null);

        sincronizacion.sincronizar();
        assertThat(titulos("camperoA")).containsExactly("Bueno");
        assertNadaPendiente();

        editar("camperoA", malo, "Corregido", HOY, null, null);
        sincronizacion.sincronizar();
        assertThat(titulos("camperoA")).containsExactly("Bueno", "Corregido");
        assertNadaPendiente();
    }

    @Test
    @DisplayName("Con un 401 pide otro access token una vez y sigue")
    void accessTokenVencido() throws Exception {
        conectar("camperoA", "camperoA");
        crear("camperoA", EST_A, "Vacunación", MANIANA, null, null);
        crear("camperoA", EST_A, "Tacto", MANIANA, null, null);
        int tokensAntes = GOOGLE.pedidos("POST /token").size();
        enElPrimero(GoogleSincronizacionIT::esAltaDeEvento, () -> GoogleFalso.error(401, "authError"));

        sincronizacion.sincronizar();

        assertThat(titulos("camperoA")).containsExactly("Tacto", "Vacunación");
        assertThat(GOOGLE.pedidos("POST /token")).hasSize(tokensAntes + 2);
        assertNadaPendiente();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({ "invalid_grant", "insufficientPermissions" })
    @DisplayName("Si Google ya no acepta el permiso pide reconectar, y al reconectar sigue sin duplicar")
    void permisoPerdido(String motivo) throws Exception {
        conectar("camperoA", "camperoA");
        JsonNode evento = crear("camperoA", EST_A, "Vacunación", MANIANA, null, null);
        sincronizacion.sincronizar();
        editar("camperoA", evento, "Aftosa", MANIANA, null, null);
        crear("camperoA", EST_A, "Tacto", MANIANA, null, null);

        GOOGLE.interceptar(p -> motivo.equals("invalid_grant")
                ? p.ruta().equals("/token") ? new Respuesta(400, INVALID_GRANT) : null
                : p.ruta().equals("/token") ? null : GoogleFalso.error(403, motivo));
        sincronizacion.sincronizar();
        assertThat(leer(pedir("GET", "", "camperoA", null)).get("estado").asText()).isEqualTo("RECONECTAR");
        pasan(Duration.ofHours(1));
        assertNadaPendiente();

        GOOGLE.andar();
        conectar("camperoA", "camperoA");
        sincronizacion.sincronizar();
        assertThat(GOOGLE.calendarios("camperoA")).hasSize(1);
        assertThat(titulos("camperoA")).containsExactly("Aftosa", "Tacto");
        assertNadaPendiente();
    }

    @Test
    @DisplayName("Con Google caído, crear, editar y borrar eventos funciona igual")
    void googleCaido() throws Exception {
        conectar("camperoA", "camperoA");
        GOOGLE.caer();
        JsonNode evento = crear("camperoA", EST_A, "Vacunación", MANIANA, null, null);
        JsonNode otro = crear("camperoA", EST_A, "Tacto", MANIANA, null, null);
        sincronizacion.sincronizar();
        int pedidosAntes = GOOGLE.pedidos().size();
        editar("camperoA", evento, "Aftosa", MANIANA, null, null);
        borrar("camperoA", otro);
        assertThat(GOOGLE.pedidos()).as("guardar no llama a Google").hasSize(pedidosAntes);

        GOOGLE.andar();
        pasan(Duration.ofHours(1));
        sincronizacion.sincronizar();
        assertThat(titulos("camperoA")).containsExactly("Aftosa");
    }

    // ── Lo que el usuario cambia en Google ───────────────────────────────────

    @Test
    @DisplayName("Si el usuario borró el calendario en Google, se crea de nuevo con lo que viene")
    void calendarioBorradoEnGoogle() throws Exception {
        conectar("camperoA", "camperoA");
        crear("camperoA", EST_A, "Vacunación", MANIANA, null, null);
        JsonNode evento = crear("camperoA", EST_A, "Tacto", MANIANA, null, null);
        sincronizacion.sincronizar();
        GOOGLE.borrarCalendario(GOOGLE.calendarios("camperoA").get(0));

        editar("camperoA", evento, "Tacto 2", MANIANA, null, null);
        sincronizacion.sincronizar();
        pasan(Duration.ofMinutes(1));
        sincronizacion.sincronizar();

        assertThat(titulosPorCalendario("camperoA"))
                .isEqualTo(Map.of("VigIA · Fixture A", List.of("Tacto 2", "Vacunación")));
        assertNadaPendiente();
    }

    @Test
    @DisplayName("Si el usuario borró una copia en Google, vuelve al editar el evento, y borrarlo no es un error")
    void copiaBorradaEnGoogle() throws Exception {
        conectar("camperoA", "camperoA");
        JsonNode evento = crear("camperoA", EST_A, "Vacunación", MANIANA, null, null);
        JsonNode otro = crear("camperoA", EST_A, "Tacto", MANIANA, null, null);
        sincronizacion.sincronizar();
        GOOGLE.calendarios("camperoA").get(0).eventos().values()
                .forEach(copia -> ((ObjectNode) copia).put("status", "cancelled"));

        editar("camperoA", evento, "Aftosa", MANIANA, null, null);
        borrar("camperoA", otro);
        sincronizacion.sincronizar();

        assertThat(titulos("camperoA")).containsExactly("Aftosa");
        assertNadaPendiente();
    }

    // ── Perder y recuperar el acceso ─────────────────────────────────────────

    @Test
    @DisplayName("Al dejar un establecimiento se borra su calendario, aunque el envío esté apagado, y no los otros")
    void miembroRemovido() throws Exception {
        conectar("productorAmbos", "productorAmbos");
        JsonNode evento = crear("productorA", EST_A, "De A", MANIANA, null, null);
        crear("productorB", EST_B, "De B", MANIANA, null, null);
        sincronizacion.sincronizar();
        pedir("PATCH", "", "productorAmbos", Map.of("envioActivo", false));

        jdbcTemplate.update("UPDATE empleado SET activo = 0 WHERE usuario_id = ? AND establecimiento_id = ?",
                idUsuario(email("productorAmbos")), idEstablecimiento(EST_A));
        editar("productorA", evento, "De A, secreto", MANIANA, null, null);
        sincronizacion.sincronizar();

        assertThat(titulosPorCalendario("productorAmbos")).isEqualTo(Map.of("VigIA · Fixture B", List.of("De B")));
        assertNadaPendiente();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "UPDATE establecimientos SET activo = %d WHERE nombre = 'Fixture A'",
            "UPDATE usuarios SET activo = %d WHERE email = 'campero.a@fixture.vigia.test'",
            "UPDATE empleado SET activo = %d WHERE usuario_id = (SELECT id FROM usuarios WHERE email LIKE 'campero.a@%%')"
    })
    @DisplayName("Al desactivar el establecimiento, el usuario o la membresía se borra el calendario; al volver, vuelve")
    void desactivarYReactivar(String cambio) throws Exception {
        conectar("camperoA", "camperoA");
        crear("productorA", EST_A, "Vacunación", MANIANA, null, null);
        sincronizacion.sincronizar();

        jdbcTemplate.update(cambio.formatted(0));
        sincronizacion.sincronizar();
        assertThat(GOOGLE.calendarios("camperoA")).isEmpty();
        assertNadaPendiente();

        jdbcTemplate.update(cambio.formatted(1));
        sincronizacion.sincronizar();
        assertThat(titulosPorCalendario("camperoA"))
                .isEqualTo(Map.of("VigIA · Fixture A", List.of("Vacunación")));
        assertNadaPendiente();
    }

    // ── La casilla y la conexión ─────────────────────────────────────────────

    @Test
    @DisplayName("Con el envío apagado las copias quedan como están, y al prenderlo se ponen al día")
    void apagarYPrender() throws Exception {
        conectar("camperoA", "camperoA");
        JsonNode editado = crear("camperoA", EST_A, "Vacunación", MANIANA, null, null);
        JsonNode borrado = crear("camperoA", EST_A, "Tacto", MANIANA, null, null);
        sincronizacion.sincronizar();

        pedir("PATCH", "", "camperoA", Map.of("envioActivo", false));
        editar("camperoA", editado, "Aftosa", MANIANA, null, null);
        borrar("camperoA", borrado);
        crear("camperoA", EST_A, "Pesaje", MANIANA, null, null);
        assertNadaPendiente();
        assertThat(titulos("camperoA")).containsExactly("Tacto", "Vacunación");

        pedir("PATCH", "", "camperoA", Map.of("envioActivo", true));
        sincronizacion.sincronizar();
        assertThat(titulos("camperoA")).containsExactly("Aftosa", "Pesaje");
        assertNadaPendiente();
    }

    @Test
    @DisplayName("Volver a prender el envío o a conectar no espera el reintento pendiente")
    void prenderNoEspera() throws Exception {
        List<Callable<MvcResult>> formas = List.of(
                () -> pedir("PATCH", "", "camperoA", Map.of("envioActivo", true)),
                () -> conectar("camperoA", "camperoA"));
        conectar("camperoA", "camperoA");
        for (Callable<MvcResult> forma : formas) {
            crear("camperoA", EST_A, "Vacunación", MANIANA, null, null);
            GOOGLE.interceptar(p -> esAltaDeEvento(p) ? GoogleFalso.error(500, "backendError") : null);
            sincronizacion.sincronizar();
            GOOGLE.andar();
            assertNadaPendiente();

            int copiadosAntes = titulos("camperoA").size();
            if (formas.indexOf(forma) == 0) {
                pedir("PATCH", "", "camperoA", Map.of("envioActivo", false));
            }
            forma.call();
            sincronizacion.sincronizar();
            assertThat(titulos("camperoA")).hasSize(copiadosAntes + 1);
        }
    }

    @Test
    @DisplayName("Apagar el envío en medio de una corrida la frena, y la casilla queda como la dejó el usuario")
    void apagarDuranteLaCorrida() throws Exception {
        conectar("camperoA", "camperoA");
        JsonNode primero = crear("camperoA", EST_A, "Primero", HOY, null, null);
        crear("camperoA", EST_A, "Segundo", MANIANA, null, null);
        enElPrimero(GoogleSincronizacionIT::esAltaDeEvento, () -> {
            pedir("PATCH", "", "camperoA", Map.of("envioActivo", false));
            return null;
        });

        sincronizacion.sincronizar();
        assertThat(titulos("camperoA")).containsExactly("Primero");
        assertThat(leer(pedir("GET", "", "camperoA", null)).get("envioActivo").asBoolean()).isFalse();
        assertNadaPendiente();

        // La copia que estaba en camino quedó anotada: si no, nadie la borraría.
        borrar("camperoA", primero);
        pedir("PATCH", "", "camperoA", Map.of("envioActivo", true));
        sincronizacion.sincronizar();
        assertThat(titulos("camperoA")).containsExactly("Segundo");
    }

    @ParameterizedTest(name = "mientras crea el {0}")
    @CsvSource({ "calendario", "evento" })
    @DisplayName("Desconectar en medio de una corrida la frena y no deja nada en Google ni en VigIA")
    void desconectarDuranteLaCorrida(String queCrea) throws Exception {
        conectar("productorAmbos", "productorAmbos");
        crear("productorA", EST_A, "De A", MANIANA, null, null);
        crear("productorB", EST_B, "De B", MANIANA, null, null);
        enElPrimero(p -> queCrea.equals("evento") ? esAltaDeEvento(p) : esAltaDeCalendario(p), () -> {
            assertThat(leer(pedir("DELETE", "", "productorAmbos", null)).get("calendariosEliminados").asBoolean())
                    .isTrue();
            return null;
        });

        sincronizacion.sincronizar();

        assertThat(GOOGLE.calendarios("productorAmbos")).isEmpty();
        assertThat(leer(pedir("GET", "", "productorAmbos", null)).get("estado").asText()).isEqualTo("DESCONECTADO");
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM google_calendarios", Integer.class)).isZero();
        assertNadaPendiente();
    }

    @Test
    @DisplayName("Mientras se borran los calendarios al desconectar, ninguna corrida crea otro")
    void corridaDuranteLaDesconexion() throws Exception {
        conectar("productorAmbos", "productorAmbos");
        crear("productorA", EST_A, "De A", MANIANA, null, null);
        sincronizacion.sincronizar();
        crear("productorB", EST_B, "De B", MANIANA, null, null);
        enElPrimero(p -> p.metodo().equals("DELETE"), () -> {
            sincronizacion.sincronizar();
            return null;
        });

        pedir("DELETE", "", "productorAmbos", null);

        assertThat(GOOGLE.calendarios("productorAmbos")).isEmpty();
    }

    @Test
    @DisplayName("Reconectar en medio de una corrida que falla no hace esperar a la conexión nueva")
    void reconectarDuranteLaCorrida() throws Exception {
        conectar("camperoA", "camperoA");
        crear("camperoA", EST_A, "Vacunación", MANIANA, null, null);
        for (Respuesta falla : List.of(GoogleFalso.error(500, "backendError"),
                GoogleFalso.error(403, "insufficientPermissions"))) {
            enElPrimero(GoogleSincronizacionIT::esAltaDeEvento, () -> {
                conectar("camperoA", "camperoA");
                return falla;
            });
            sincronizacion.sincronizar();
            assertConectado("camperoA");
        }

        sincronizacion.sincronizar();
        assertThat(titulos("camperoA")).containsExactly("Vacunación");
        assertNadaPendiente();

        // Si en cambio la copia llegó, queda anotada aunque la corrida ya no siga: borrar el evento la borra.
        JsonNode evento = crear("camperoA", EST_A, "Tacto", MANIANA, null, null);
        enElPrimero(GoogleSincronizacionIT::esAltaDeEvento, () -> {
            conectar("camperoA", "camperoA");
            return null;
        });
        sincronizacion.sincronizar();
        borrar("camperoA", evento);
        sincronizacion.sincronizar();
        assertThat(titulos("camperoA")).containsExactly("Vacunación");
    }

    @Test
    @DisplayName("La descripción llega a Google como texto, no como HTML, y al vaciarla se borra")
    void descripcion() throws Exception {
        conectar("camperoA", "camperoA");
        Map<String, Object> cuerpo = cuerpo("Pesada", MANIANA, null, null);
        cuerpo.put("descripcion", "Apartar <300 kg\n<a href=x>A & B</a>");
        JsonNode creado = leer(pedirApi("POST", "/establecimientos/" + idEstablecimiento(EST_A) + "/eventos", "camperoA",
                cuerpo));
        sincronizacion.sincronizar();
        assertThat(evento("camperoA").path("description").asText())
                .isEqualTo("Apartar &lt;300 kg\n&lt;a href=x>A &amp; B&lt;/a>");

        editar("camperoA", creado, "Pesada", MANIANA, null, null);
        sincronizacion.sincronizar();
        assertThat(evento("camperoA").path("description").asText("")).isIn("", "null");
    }

    // ── Logs ─────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Una línea por usuario con trabajo, con ids y cantidades, sin títulos, emails ni tokens ni en TRACE")
    void logs(CapturedOutput salida) throws Exception {
        List<String> loggers = List.of("org.springframework.web", "org.springframework.http", "dev.vigia");
        conectar("camperoA", "camperoA");
        crear("camperoA", EST_A, "Titulo-privado", MANIANA, null, "Lugar-privado");
        JsonNode rechazado = crear("camperoA", EST_A, "Rechazado-privado", MANIANA, null, null);
        // Google repite en el error lo que se le mandó.
        GOOGLE.interceptar(p -> p.json() != null && p.json().path("summary").asText().equals("Rechazado-privado")
                ? new Respuesta(400, "{\"error\":{\"message\":\"" + p.authorization() + " Rechazado-privado\"}}") : null);
        int antes = salida.getAll().length();
        String corrida;
        loggers.forEach(logger -> logs.setLogLevel(logger, LogLevel.TRACE));
        try {
            sincronizacion.sincronizar();
            corrida = salida.getAll().substring(antes);
        } finally {
            loggers.forEach(logger -> logs.setLogLevel(logger, null));
        }

        Long usuario = idUsuario(email("camperoA"));
        assertThat(corrida)
                .containsOnlyOnce("Google Calendar del usuario " + usuario + ": 1 eventos enviados, 0 borrados, 1 rechazados")
                .contains("Google rechazó el evento " + rechazado.get("id") + " del usuario " + usuario)
                .doesNotContain("-privado", "access-camperoA", "refresh-camperoA", cuentaDeGoogle, email("camperoA"));

        antes = salida.getAll().length();
        sincronizacion.sincronizar();
        assertThat(salida.getAll().substring(antes)).as("sin nada que hacer").isEmpty();
    }

    // ── Apoyo ────────────────────────────────────────────────────────────────

    private JsonNode crear(String clave, String establecimiento, String titulo, LocalDate fecha, String hora,
            String lugar) throws Exception {
        MvcResult resultado = pedirApi("POST", "/establecimientos/" + idEstablecimiento(establecimiento) + "/eventos",
                clave, cuerpo(titulo, fecha, hora, lugar));
        assertThat(estado(resultado)).as(texto(resultado)).isBetween(200, 201);
        return leer(resultado);
    }

    private JsonNode editar(String clave, JsonNode evento, String titulo, LocalDate fecha, String hora, String lugar)
            throws Exception {
        Map<String, Object> cuerpo = cuerpo(titulo, fecha, hora, lugar);
        cuerpo.put("version", evento.get("version").asLong());
        MvcResult resultado = pedirApi("PUT", "/eventos/" + evento.get("id"), clave, cuerpo);
        assertThat(estado(resultado)).as(texto(resultado)).isEqualTo(200);
        return leer(resultado);
    }

    private void borrar(String clave, JsonNode evento) throws Exception {
        assertThat(estado(pedirApi("DELETE", "/eventos/" + evento.get("id"), clave, null))).isEqualTo(204);
    }

    private static Map<String, Object> cuerpo(String titulo, LocalDate fecha, String hora, String lugar) {
        Map<String, Object> cuerpo = new HashMap<>();
        cuerpo.put("titulo", titulo);
        cuerpo.put("tipo", "SANITARIO");
        cuerpo.put("fecha", fecha.toString());
        cuerpo.put("hora", hora);
        cuerpo.put("lugar", lugar);
        return cuerpo;
    }

    /** Lo que ve el usuario en sus calendarios de VigIA: "título, inicio a fin[, lugar]", ordenado. */
    private List<String> agenda(String clave) {
        return GOOGLE.calendarios(clave).stream().flatMap(calendario -> calendario.vigentes().stream())
                .map(e -> e.path("summary").asText() + ", " + momento(e.path("start")) + " a " + momento(e.path("end"))
                        + (e.has("location") ? ", " + e.path("location").asText() : ""))
                .sorted().toList();
    }

    private static String momento(JsonNode momento) {
        return momento.has("date") ? momento.get("date").asText() : momento.path("dateTime").asText();
    }

    private List<String> titulos(String clave) {
        return GOOGLE.calendarios(clave).stream().flatMap(calendario -> titulos(calendario).stream()).sorted().toList();
    }

    private static List<String> titulos(Calendario calendario) {
        return calendario.vigentes().stream().map(e -> e.path("summary").asText()).sorted().toList();
    }

    /** Falla si hay dos calendarios con el mismo nombre. */
    private Map<String, List<String>> titulosPorCalendario(String clave) {
        return GOOGLE.calendarios(clave).stream().collect(Collectors.toMap(Calendario::nombre,
                GoogleSincronizacionIT::titulos));
    }

    private JsonNode evento(String clave) {
        List<JsonNode> eventos = GOOGLE.calendarios(clave).get(0).vigentes();
        assertThat(eventos).hasSize(1);
        return eventos.get(0);
    }

    /** Otra corrida no le manda nada a Google. */
    private void assertNadaPendiente() {
        int antes = GOOGLE.pedidos().size();
        sincronizacion.sincronizar();
        assertThat(GOOGLE.pedidos()).hasSize(antes);
    }

    private void assertConectado(String clave) throws Exception {
        assertThat(leer(pedir("GET", "", clave, null)).get("estado").asText()).isEqualTo("CONECTADO");
    }

    private void pasan(Duration tiempo) {
        jdbcTemplate.update("UPDATE google_conexiones SET proximo_intento = proximo_intento - make_interval(secs => ?)",
                (double) tiempo.toSeconds());
    }

    /** Cuando llega el primer pedido así, corre eso antes de contestarlo. Con null, el pedido sigue su curso. */
    private void enElPrimero(Predicate<Pedido> cual, Callable<Respuesta> accion) {
        AtomicBoolean paso = new AtomicBoolean();
        GOOGLE.interceptar(pedido -> {
            if (!cual.test(pedido) || !paso.compareAndSet(false, true)) {
                return null;
            }
            try {
                return accion.call();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static boolean esAltaDeCalendario(Pedido pedido) {
        return pedido.metodo().equals("POST") && pedido.ruta().endsWith("/calendars");
    }

    private static boolean esAltaDeEvento(Pedido pedido) {
        return pedido.metodo().equals("POST") && pedido.ruta().endsWith("/events");
    }

    private static boolean esDe(String clave, Pedido pedido) {
        return ("Bearer access-" + clave).equals(pedido.authorization());
    }
}
