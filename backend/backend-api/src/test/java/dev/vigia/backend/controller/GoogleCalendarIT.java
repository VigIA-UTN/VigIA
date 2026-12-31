package dev.vigia.backend.controller;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.vigia.backend.fixture.GoogleFalso.Pedido;
import dev.vigia.backend.fixture.GoogleFalso.Respuesta;
import dev.vigia.backend.security.CifradorTokenGoogle;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Conexión con Google Calendar y lectura de eventos personales, contra un Google simulado por HTTP. Sin las variables
 * de entorno lo prueba {@link GoogleCalendarSinConfigurarIT}; los roles, {@link MatrizPermisosIT}.
 */
@DisplayName("Google Calendar: conexión y eventos personales — IT")
@ExtendWith(OutputCaptureExtension.class)
class GoogleCalendarIT extends GoogleItBase {

    private static final String BASE = "/api/v1/google-calendar";

    @Autowired
    private CifradorTokenGoogle cifrador;

    @Autowired
    private LoggingSystem logs;

    @Value("${jwt.secret}")
    private String secretoJwt;

    // ── Conectar ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("La URL de Google pide solo el permiso para crear calendarios, con acceso permanente")
    void urlDeAutorizacion() throws Exception {
        Map<String, String> parametros = parametros(autorizacion("camperoA"));

        assertThat(parametros).containsEntry("client_id", "id-del-cliente")
                .containsEntry("redirect_uri", "http://localhost:5173/calendario/google")
                .containsEntry("response_type", "code")
                .containsEntry("access_type", "offline")
                .containsEntry("prompt", "consent select_account")
                .containsEntry("include_granted_scopes", "true")
                .containsEntry("scope", "openid email " + CALENDARIO)
                .doesNotContainKey("login_hint");
    }

    @Test
    @DisplayName("Conectar guarda el token cifrado, prende el envío y deja la lectura apagada")
    void conectar() throws Exception {
        assertEstado(leer(pedir("GET", "", "camperoA", null)), "DESCONECTADO", null, false, false);

        MvcResult resultado = conectar("camperoA", "uno");

        assertThat(estado(resultado)).isEqualTo(200);
        assertEstado(leer(resultado), "CONECTADO", "persona@gmail.com", true, false);
        assertEstado(leer(pedir("GET", "", "camperoA", null)), "CONECTADO", "persona@gmail.com", true, false);
        assertThat(GOOGLE.pedidos()).singleElement().extracting(Pedido::parametros).isEqualTo(Map.of(
                "grant_type", "authorization_code", "code", "uno", "client_id", "id-del-cliente",
                "client_secret", SECRETO_CLIENTE, "redirect_uri", "http://localhost:5173/calendario/google"));
        String guardado = columna("refresh_token_cifrado", "camperoA");
        assertThat(guardado).doesNotContain("refresh-uno")
                .doesNotContain(Base64.getEncoder().encodeToString("refresh-uno".getBytes(StandardCharsets.UTF_8)));
        assertThat(cifrador.descifrar(guardado)).contains("refresh-uno");
    }

    @Test
    @DisplayName("Rechaza el state de otro usuario, y cada uno sigue sin conexión")
    void stateDeOtroUsuario() throws Exception {
        assertStateRechazado(stateDe("productorA"));
    }

    @Test
    @DisplayName("El state vence a los 10 minutos")
    void stateVencido() throws Exception {
        ObjectNode datos = (ObjectNode) objectMapper.readTree(
                Base64.getUrlDecoder().decode(stateDe("camperoA").split("\\.")[1]));
        assertThat(datos.get("exp").asLong() - Instant.now().getEpochSecond()).isBetween(580L, 600L);

        assertStateRechazado(firmar(datos.deepCopy().put("exp", Instant.now().getEpochSecond() - 1)));
        // Lo único que cambia es el vencimiento: el mismo state sin vencer sirve.
        assertThat(estado(conectarCon("camperoA", "uno", firmar(datos)))).isEqualTo(200);
    }

    @Test
    @DisplayName("Rechaza un state alterado o que no es un token")
    void stateAlterado() throws Exception {
        String[] ajeno = stateDe("productorA").split("\\.");
        String[] propio = stateDe("camperoA").split("\\.");

        assertStateRechazado(ajeno[0] + "." + propio[1] + "." + ajeno[2]);
        assertStateRechazado(propio[0] + "." + propio[1] + ".");
        assertStateRechazado("cualquier-cosa");
    }

    @Test
    @DisplayName("Un JWT de login no sirve como state, ni un state como JWT de login")
    void stateYLoginNoSeMezclan() throws Exception {
        assertStateRechazado(token("camperoA"));

        String state = stateDe("camperoA");
        assertThat(estado(mockMvc.perform(MockMvcRequestBuilders.get(BASE).header("Authorization", "Bearer " + state))
                .andReturn())).isEqualTo(401);
        assertThat(estado(mockMvc.perform(MockMvcRequestBuilders.get(BASE).param("token", state)).andReturn()))
                .isEqualTo(401);
    }

    private void assertStateRechazado(String state) throws Exception {
        assertError(conectarCon("camperoA", "uno", state), 400, "El enlace de Google venció o no es tuyo");
        assertThat(GOOGLE.pedidos()).isEmpty();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM google_conexiones", Integer.class)).isZero();
    }

    @Test
    @DisplayName("Sin el permiso para crear calendarios no hay conexión, y el mensaje dice cuál falta")
    void sinPermisoDeCalendario() throws Exception {
        permisosDados = LECTURA;

        assertError(conectar("camperoA", "uno"), 400, "Falta el permiso para crear el calendario de VigIA");
        assertEstado(leer(pedir("GET", "", "camperoA", null)), "DESCONECTADO", null, false, false);
    }

    @Test
    @DisplayName("Si Google no manda el refresh token, no hay conexión")
    void sinRefreshToken() throws Exception {
        GOOGLE.responder("POST /token", 200, canje(null));

        assertError(conectar("camperoA", "uno"), 502, "Google no dio un acceso permanente");
        assertEstado(leer(pedir("GET", "", "camperoA", null)), "DESCONECTADO", null, false, false);
    }

    @Test
    @DisplayName("Un código vencido o ya usado da 400, no 409")
    void codigoUsado() throws Exception {
        GOOGLE.responder("POST /token", 400, INVALID_GRANT);

        assertError(conectar("camperoA", "uno"), 400, "El código de Google venció o ya se usó");
    }

    @Test
    @DisplayName("Con una cuenta conectada, otra cuenta da 409 y no cambia nada")
    void otraCuentaDeGoogle() throws Exception {
        conectar("camperoA", "uno");
        cuentaDeGoogle = "otra@gmail.com";

        assertError(conectar("camperoA", "dos"), 409, "Ya conectaste la cuenta persona@gmail.com");
        assertThat(cifrador.descifrar(columna("refresh_token_cifrado", "camperoA"))).contains("refresh-uno");
        assertThat(columna("google_email", "camperoA")).isEqualTo("persona@gmail.com");
    }

    @Test
    @DisplayName("Reconectar sugiere la misma cuenta, reemplaza el token y conserva las preferencias")
    void reconectar() throws Exception {
        conectarConLectura("camperoA", "uno");
        pedir("PATCH", "", "camperoA", Map.of("envioActivo", false));
        jdbcTemplate.update("UPDATE google_conexiones SET estado = 'RECONECTAR', refresh_token_cifrado = NULL, "
                + "intentos = 4, proximo_intento = now()");
        assertEstado(leer(pedir("GET", "", "camperoA", null)), "RECONECTAR", "persona@gmail.com", false, true);

        // Google no distingue mayúsculas en la cuenta.
        cuentaDeGoogle = "Persona@gmail.com";
        permisosDados = CALENDARIO + " " + LECTURA;
        String url = autorizacion("camperoA");
        assertThat(parametros(url)).containsEntry("login_hint", "persona@gmail.com")
                .containsEntry("scope", "openid email " + CALENDARIO + " " + LECTURA);
        MvcResult resultado = conectarCon("camperoA", "dos", parametros(url).get("state"));

        assertEstado(leer(resultado), "CONECTADO", "Persona@gmail.com", false, true);
        assertThat(cifrador.descifrar(columna("refresh_token_cifrado", "camperoA"))).contains("refresh-dos");
        assertThat(columna("intentos", "camperoA")).isEqualTo("0");
        assertThat(columna("proximo_intento", "camperoA")).isNull();
    }

    // ── Preferencias ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("Prender la lectura sin permiso devuelve la URL para darlo, y queda prendida solo al volver")
    void prenderLectura() throws Exception {
        conectar("camperoA", "uno");

        JsonNode respuesta = leer(pedir("PATCH", "", "camperoA", Map.of("lecturaActiva", true)));

        assertEstado(respuesta, "CONECTADO", "persona@gmail.com", true, false);
        Map<String, String> parametros = parametros(respuesta.get("autorizacionUrl").asText());
        assertThat(parametros).containsEntry("scope", "openid email " + CALENDARIO + " " + LECTURA)
                .containsEntry("login_hint", "persona@gmail.com");

        // El usuario destilda el permiso: la conexión sigue, sin lectura.
        assertEstado(leer(conectarCon("camperoA", "dos", parametros.get("state"))),
                "CONECTADO", "persona@gmail.com", true, false);
        permisosDados = CALENDARIO + " " + LECTURA;
        assertEstado(leer(conectarCon("camperoA", "tres", parametros.get("state"))),
                "CONECTADO", "persona@gmail.com", true, true);
    }

    @Test
    @DisplayName("Con el permiso ya dado, la lectura se apaga y se prende sin volver a Google")
    void apagarYPrenderLectura() throws Exception {
        conectarConLectura("camperoA", "uno");

        for (boolean activa : new boolean[] { false, true }) {
            JsonNode respuesta = leer(pedir("PATCH", "", "camperoA", Map.of("lecturaActiva", activa)));
            assertEstado(respuesta, "CONECTADO", "persona@gmail.com", true, activa);
            assertThat(respuesta.get("autorizacionUrl").isNull()).isTrue();
            assertEstado(leer(pedir("GET", "", "camperoA", null)), "CONECTADO", "persona@gmail.com", true, activa);
        }
    }

    @Test
    @DisplayName("Un permiso de lectura que Google arrastra de antes no prende la lectura si nadie la pidió")
    void permisoArrastrado() throws Exception {
        permisosDados = CALENDARIO + " " + LECTURA;

        assertEstado(leer(conectar("camperoA", "uno")), "CONECTADO", "persona@gmail.com", true, false);
        assertThat(leer(pedir("PATCH", "", "camperoA", Map.of("lecturaActiva", true))).get("lecturaActiva").asBoolean())
                .isTrue();
    }

    @Test
    @DisplayName("Sin conexión, cambiar las preferencias da 409")
    void preferenciasSinConexion() throws Exception {
        assertError(pedir("PATCH", "", "camperoA", Map.of("envioActivo", true)), 409, "Primero conectá");
    }

    // ── Desconectar ──────────────────────────────────────────────────────────

    @Test
    @DisplayName("Desconectar borra los calendarios de Google, revoca el permiso y no deja nada guardado")
    void desconectar() throws Exception {
        conectar("productorAmbos", "uno");
        copiarCalendario("productorAmbos", EST_A, "a@group.calendar.google.com");
        copiarCalendario("productorAmbos", EST_B, "b@group.calendar.google.com");
        // El segundo ya lo había borrado el usuario en Google.
        GOOGLE.responder("DELETE /calendar/v3/calendars/a@group.calendar.google.com", 204, "");
        GOOGLE.responder("DELETE /calendar/v3/calendars/b@group.calendar.google.com", 410, "{}");

        assertThat(leer(pedir("DELETE", "", "productorAmbos", null)).get("calendariosEliminados").asBoolean()).isTrue();

        assertThat(GOOGLE.pedidos()).filteredOn(p -> p.metodo().equals("DELETE")).hasSize(2)
                .allSatisfy(p -> assertThat(p.authorization()).isEqualTo("Bearer access-uno"));
        assertThat(GOOGLE.pedidos("POST /revoke")).singleElement()
                .satisfies(p -> assertThat(p.parametros()).containsEntry("token", "refresh-uno"));
        assertSinNadaGuardado("productorAmbos");

        // Otra vez: no hay nada que hacer y no es un error.
        int pedidosAntes = GOOGLE.pedidos().size();
        assertThat(leer(pedir("DELETE", "", "productorAmbos", null)).get("calendariosEliminados").asBoolean()).isTrue();
        assertThat(GOOGLE.pedidos()).hasSize(pedidosAntes);
    }

    @Test
    @DisplayName("Si un calendario no se pudo borrar, borra los demás, avisa y desconecta igual")
    void desconectarConUnaFalla() throws Exception {
        conectar("productorAmbos", "uno");
        copiarCalendario("productorAmbos", EST_A, "a");
        copiarCalendario("productorAmbos", EST_B, "b");
        GOOGLE.responder("DELETE /calendar/v3/calendars/a", 500, "{}");
        GOOGLE.responder("DELETE /calendar/v3/calendars/b", 204, "");

        assertThat(leer(pedir("DELETE", "", "productorAmbos", null)).get("calendariosEliminados").asBoolean()).isFalse();

        assertThat(GOOGLE.pedidos("DELETE /calendar/v3/calendars/a")).hasSize(1);
        assertThat(GOOGLE.pedidos("DELETE /calendar/v3/calendars/b")).hasSize(1);
        assertSinNadaGuardado("productorAmbos");
    }

    @Test
    @DisplayName("Con Google caído, desconecta igual y avisa que puede quedar un calendario")
    void desconectarConGoogleCaido() throws Exception {
        conectar("camperoA", "uno");
        copiarCalendario("camperoA", EST_A, "a");
        GOOGLE.caer();

        MvcResult resultado = pedir("DELETE", "", "camperoA", null);

        assertThat(estado(resultado)).isEqualTo(200);
        assertThat(leer(resultado).get("calendariosEliminados").asBoolean()).isFalse();
        assertSinNadaGuardado("camperoA");
    }

    private void copiarCalendario(String clave, String establecimiento, String calendarId) {
        jdbcTemplate.update("INSERT INTO google_calendarios VALUES (?, ?, ?)", idUsuario(email(clave)),
                idEstablecimiento(establecimiento), calendarId);
        jdbcTemplate.update("INSERT INTO google_eventos (usuario_id, evento_id, establecimiento_id, version_enviada) "
                + "VALUES (?, ?, ?, 0)", idUsuario(email(clave)), idEstablecimiento(establecimiento),
                idEstablecimiento(establecimiento));
    }

    private void assertSinNadaGuardado(String clave) throws Exception {
        for (String tabla : List.of("google_conexiones", "google_calendarios", "google_eventos")) {
            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM " + tabla, Integer.class)).as(tabla).isZero();
        }
        assertEstado(leer(pedir("GET", "", clave, null)), "DESCONECTADO", null, false, false);
    }

    // ── Eventos personales ───────────────────────────────────────────────────

    @ParameterizedTest(name = "JVM en {0}")
    @ValueSource(strings = { "UTC", "America/Argentina/Buenos_Aires", "Asia/Tokyo" })
    @DisplayName("Cada evento cae en su día argentino, con un ítem por día si dura varios")
    void eventosPorDia(String zonaDeLaJvm) throws Exception {
        conectarConLectura("camperoA", "uno");
        responderEventos("""
                {"items":[
                  {"summary":"Noche","start":{"dateTime":"2026-05-11T01:30:00Z"},"end":{"dateTime":"2026-05-11T02:30:00Z"}},
                  {"summary":"Cruza la medianoche","start":{"dateTime":"2026-05-12T22:00:00-03:00"},
                   "end":{"dateTime":"2026-05-13T02:00:00-03:00"}},
                  {"summary":"Hasta las 00:00","start":{"dateTime":"2026-05-14T20:00:00-03:00"},
                   "end":{"dateTime":"2026-05-15T00:00:00-03:00"}},
                  {"summary":"Sin duración","start":{"dateTime":"2026-05-15T00:00:00-03:00"},
                   "end":{"dateTime":"2026-05-15T00:00:00-03:00"}},
                  {"summary":"Un día","start":{"date":"2026-05-16"},"end":{"date":"2026-05-17"}},
                  {"summary":"Vacaciones","start":{"date":"2026-05-18"},"end":{"date":"2026-05-21"}},
                  {"summary":"Desde antes","start":{"dateTime":"2026-05-08T09:00:00-03:00"},
                   "end":{"dateTime":"2026-05-10T12:00:00-03:00"}},
                  {"summary":"Hasta después","start":{"date":"2026-05-31"},"end":{"date":"2026-06-05"}},
                  {"summary":"Cancelado","status":"cancelled","start":{"date":"2026-05-16"},"end":{"date":"2026-05-17"}},
                  {"id":"cancelado-sin-fechas","status":"cancelled"},
                  {"start":{"dateTime":"2026-05-16T08:05:00-03:00"},"end":{"dateTime":"2026-05-16T09:00:00-03:00"}}
                ]}""");

        TimeZone zona = TimeZone.getDefault();
        MvcResult resultado;
        try {
            TimeZone.setDefault(TimeZone.getTimeZone(zonaDeLaJvm));
            resultado = pedirEventos("camperoA", "2026-05-10", "2026-05-31");
        } finally {
            TimeZone.setDefault(zona);
        }

        assertThat(resumen(resultado)).containsExactly(
                "2026-05-10 null Desde antes",
                "2026-05-10 22:30 Noche",
                "2026-05-12 22:00 Cruza la medianoche",
                "2026-05-13 null Cruza la medianoche",
                "2026-05-14 20:00 Hasta las 00:00",
                "2026-05-15 00:00 Sin duración",
                "2026-05-16 null Un día",
                "2026-05-16 08:05 (Sin título)",
                "2026-05-18 null Vacaciones",
                "2026-05-19 null Vacaciones",
                "2026-05-20 null Vacaciones",
                "2026-05-31 null Hasta después");
        assertThat(resultado.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(pedidosDeEventos()).singleElement().satisfies(pedido -> {
            assertThat(pedido.authorization()).isEqualTo("Bearer access-uno");
            assertThat(pedido.parametros()).containsEntry("singleEvents", "true")
                    .containsEntry("orderBy", "startTime")
                    .containsEntry("eventTypes", "default,outOfOffice,fromGmail")
                    .containsEntry("timeZone", "America/Argentina/Buenos_Aires")
                    .containsEntry("timeMin", "2026-05-10T00:00:00-03:00")
                    .containsEntry("timeMax", "2026-06-01T00:00:00-03:00")
                    .doesNotContainKey("pageToken");
        });
    }

    @Test
    @DisplayName("Lee todas las páginas")
    void paginas() throws Exception {
        conectarConLectura("camperoA", "uno");
        GOOGLE.responder("GET /calendar/v3/calendars/primary/events", pedido -> {
            String pagina = pedido.parametros().getOrDefault("pageToken", "");
            // Con caracteres que se rompen si no se codifican en la URL.
            String siguiente = Map.of("", "2+/=&", "2+/=&", "3").get(pagina);
            return new Respuesta(200, "{\"items\":[{\"summary\":\"Página " + pagina + "\","
                    + "\"start\":{\"date\":\"2026-05-10\"},\"end\":{\"date\":\"2026-05-11\"}}]"
                    + (siguiente == null ? "" : ",\"nextPageToken\":\"" + siguiente + "\"") + "}");
        });

        assertThat(resumen(pedirEventos("camperoA", "2026-05-01", "2026-05-31"))).containsExactly(
                "2026-05-10 null Página ", "2026-05-10 null Página 2+/=&", "2026-05-10 null Página 3");
    }

    @Test
    @DisplayName("Con miles de eventos de todo el año devuelve 5000 ítems y deja de pedir páginas")
    void topeDeEventos() throws Exception {
        conectarConLectura("camperoA", "uno");
        String deTodoElAnio = "{\"summary\":\"Largo\",\"start\":{\"date\":\"2026-01-01\"},"
                + "\"end\":{\"date\":\"2027-01-01\"}}";
        // Cada una de las tres páginas trae 10 eventos de 365 días: el tope se llena en el medio de la segunda.
        GOOGLE.responder("GET /calendar/v3/calendars/primary/events", pedido -> new Respuesta(200, "{\"items\":["
                + String.join(",", Collections.nCopies(10, deTodoElAnio)) + "]"
                + (pedidosDeEventos().size() < 3 ? ",\"nextPageToken\":\"otra\"" : "") + "}"));

        assertThat(leer(pedirEventos("camperoA", "2026-01-01", "2026-12-31"))).hasSize(5000);
        assertThat(pedidosDeEventos()).hasSize(2)
                .allSatisfy(pedido -> assertThat(pedido.parametros()).containsEntry("maxResults", "250"));
    }

    @Test
    @DisplayName("Un título de más de 200 caracteres viene recortado, sin partir un emoji")
    void tituloLargo() throws Exception {
        conectarConLectura("camperoA", "uno");
        responderEventos("{\"items\":[{\"summary\":\"" + "x".repeat(199) + "🐄 y más\","
                + "\"start\":{\"date\":\"2026-05-10\"},\"end\":{\"date\":\"2026-05-11\"}}]}");

        assertThat(resumen(pedirEventos("camperoA", "2026-05-01", "2026-05-31")))
                .containsExactly("2026-05-10 null " + "x".repeat(199) + "…");
    }

    @Test
    @DisplayName("Con la lectura apagada o sin conexión, la lista viene vacía y no se llama a Google")
    void lecturaApagada() throws Exception {
        assertThat(resumen(pedirEventos("camperoA", "2026-05-01", "2026-05-31"))).isEmpty();
        assertThat(GOOGLE.pedidos()).isEmpty();
        conectar("camperoA", "uno");

        assertThat(resumen(pedirEventos("camperoA", "2026-05-01", "2026-05-31"))).isEmpty();
        assertThat(GOOGLE.pedidos()).hasSize(1).allSatisfy(p -> assertThat(p.ruta()).isEqualTo("/token"));
    }

    @Test
    @DisplayName("Nadie ve la conexión ni los eventos de otro, aunque compartan establecimiento")
    void cadaUnoLoSuyo() throws Exception {
        conectarConLectura("camperoA", "campero");
        GOOGLE.responder("GET /calendar/v3/calendars/primary/events", pedido -> new Respuesta(200,
                "{\"items\":[{\"summary\":\"De " + pedido.authorization() + "\","
                        + "\"start\":{\"date\":\"2026-05-10\"},\"end\":{\"date\":\"2026-05-11\"}}]}"));

        assertEstado(leer(pedir("GET", "", "productorA", null)), "DESCONECTADO", null, false, false);
        assertThat(resumen(pedirEventos("productorA", "2026-05-01", "2026-05-31"))).isEmpty();

        cuentaDeGoogle = "productor@gmail.com";
        conectarConLectura("productorA", "productor");
        assertThat(resumen(pedirEventos("productorA", "2026-05-01", "2026-05-31")))
                .containsExactly("2026-05-10 null De Bearer access-productor");
        assertThat(resumen(pedirEventos("camperoA", "2026-05-01", "2026-05-31")))
                .containsExactly("2026-05-10 null De Bearer access-campero");

        pedir("DELETE", "", "productorA", null);
        assertEstado(leer(pedir("GET", "", "camperoA", null)), "CONECTADO", "persona@gmail.com", true, true);
    }

    @Test
    @DisplayName("Si Google ya no acepta el token, lo borra, pide reconectar y da 409")
    void tokenRevocado() throws Exception {
        conectarConLectura("camperoA", "uno");
        GOOGLE.responder("POST /token", 400, INVALID_GRANT);

        assertError(pedirEventos("camperoA", "2026-05-01", "2026-05-31"), 409, "Volvé a conectar");

        assertEstado(leer(pedir("GET", "", "camperoA", null)), "RECONECTAR", "persona@gmail.com", true, true);
        assertThat(columna("refresh_token_cifrado", "camperoA")).isNull();
        // Mientras no reconecte sigue dando 409, sin insistirle a Google.
        int pedidosAntes = GOOGLE.pedidos().size();
        assertError(pedirEventos("camperoA", "2026-05-01", "2026-05-31"), 409, "Volvé a conectar");
        assertThat(GOOGLE.pedidos()).hasSize(pedidosAntes);
        // Y se puede desconectar: sin token no se pueden borrar los calendarios.
        copiarCalendario("camperoA", EST_A, "a");
        assertThat(leer(pedir("DELETE", "", "camperoA", null)).get("calendariosEliminados").asBoolean()).isFalse();
        assertSinNadaGuardado("camperoA");
    }

    @Test
    @DisplayName("Una falla pasajera de Google da 502 y no pierde la conexión")
    void googleCaido() throws Exception {
        conectarConLectura("camperoA", "uno");
        GOOGLE.responder("GET /calendar/v3/calendars/primary/events", 503, "{}");
        assertError(pedirEventos("camperoA", "2026-05-01", "2026-05-31"), 502, "Google no respondió bien");

        GOOGLE.caer();
        assertError(pedirEventos("camperoA", "2026-05-01", "2026-05-31"), 502, "Google no respondió bien");
        assertEstado(leer(pedir("GET", "", "camperoA", null)), "CONECTADO", "persona@gmail.com", true, true);
    }

    @Test
    @DisplayName("El período tiene las mismas reglas que el calendario compartido")
    void periodoInvalido() throws Exception {
        assertError(pedirEventos("camperoA", "2026-05-02", "2026-05-01"), 400, "no puede ser posterior");
        assertError(pedirEventos("camperoA", "2026-01-01", "2027-01-02"), 400, "hasta 366 días");
        assertError(pedirEventos("camperoA", "ayer", "2026-05-01"), 400, "formato inválido");
        assertError(pedirEventos("camperoA", "-999999999-01-01", "-999999999-01-01"), 400, "entre los años 1999 y 2100");
        assertError(pedirEventos("camperoA", "2101-01-01", "2101-01-31"), 400, "entre los años 1999 y 2100");
    }

    // ── Nada secreto afuera ──────────────────────────────────────────────────

    @Test
    @DisplayName("Ni los logs en TRACE ni las respuestas muestran códigos, tokens, el secreto o títulos personales")
    void nadaSecretoAfuera(CapturedOutput salida) throws Exception {
        List<String> loggers = List.of("org.springframework.web", "org.springframework.http", "dev.vigia");
        StringBuilder respuestas = new StringBuilder();
        loggers.forEach(logger -> logs.setLogLevel(logger, LogLevel.TRACE));
        try {
            responderEventos("{\"items\":[{\"summary\":\"Turno-privado\",\"start\":{\"date\":\"2026-05-10\"},"
                    + "\"end\":{\"date\":\"2026-05-11\"}}]}");
            // En la respuesta de /eventos el título sí va, a su dueño.
            conectarConLectura("camperoA", "codigo-uno");
            assertThat(resumen(pedirEventos("camperoA", "2026-05-01", "2026-05-31"))).hasSize(1);

            // Google repite en el error lo que se le mandó, y RestClient lo pone en su mensaje.
            GOOGLE.responder("GET /calendar/v3/calendars/primary/events", pedido -> new Respuesta(500,
                    "{\"error\":{\"message\":\"Turno-privado " + pedido.authorization() + "\"}}"));
            respuestas.append(texto(pedirEventos("camperoA", "2026-05-01", "2026-05-31")));
            GOOGLE.responder("POST /token", pedido -> new Respuesta(400, "{\"error\":\"" + pedido.parametros() + "\"}"));
            respuestas.append(texto(pedirEventos("camperoA", "2026-05-01", "2026-05-31")));
            respuestas.append(texto(conectar("camperoA", "codigo-dos")));
            GOOGLE.responder("POST /token", pedido -> new Respuesta(200, pedido.parametros().toString()));
            respuestas.append(texto(conectar("camperoA", "codigo-tres")));
            copiarCalendario("camperoA", EST_A, "a");
            respuestas.append(texto(pedir("DELETE", "", "camperoA", null)));
        } finally {
            loggers.forEach(logger -> logs.setLogLevel(logger, null));
        }

        // Los loggers estaban prendidos: se ve el pedido, sin su contenido.
        assertThat(salida.getAll()).contains("GoogleConexionRequest[]", "la lectura de eventos (status 500");
        for (String secreto : List.of("codigo-uno", "codigo-dos", "codigo-tres", "refresh-codigo", "access-codigo",
                "access-del-canje", SECRETO_CLIENTE, CLAVE_TOKENS, "Turno-privado")) {
            assertThat(salida.getAll()).as("logs").doesNotContain(secreto);
            assertThat(respuestas).as("respuestas").doesNotContain(secreto);
        }
    }

    // ── Apoyo ────────────────────────────────────────────────────────────────

    private MvcResult pedirEventos(String clave, String desde, String hasta) throws Exception {
        return pedir("GET", "/eventos?desde=" + desde + "&hasta=" + hasta, clave, null);
    }

    /** Conecta y después prende la lectura, como el usuario. */
    private void conectarConLectura(String clave, String code) throws Exception {
        conectar(clave, code);
        String url = leer(pedir("PATCH", "", clave, Map.of("lecturaActiva", true))).get("autorizacionUrl").asText();
        permisosDados = CALENDARIO + " " + LECTURA;
        assertThat(leer(conectarCon(clave, code, parametros(url).get("state"))).get("lecturaActiva").asBoolean())
                .isTrue();
        permisosDados = CALENDARIO;
    }

    private void responderEventos(String json) {
        GOOGLE.responder("GET /calendar/v3/calendars/primary/events", 200, json);
    }

    private List<Pedido> pedidosDeEventos() {
        return GOOGLE.pedidos("GET /calendar/v3/calendars/primary/events");
    }

    /** Firma como la API, para probar un state con otros datos. */
    private String firmar(JsonNode datos) throws Exception {
        return Jwts.builder().setPayload(json(datos))
                .signWith(Keys.hmacShaKeyFor(secretoJwt.getBytes(StandardCharsets.UTF_8))).compact();
    }

    private String columna(String columna, String clave) {
        return jdbcTemplate.queryForObject("SELECT " + columna + "::text FROM google_conexiones WHERE usuario_id = ?",
                String.class, idUsuario(email(clave)));
    }

    private List<String> resumen(MvcResult resultado) throws Exception {
        assertThat(estado(resultado)).as(texto(resultado)).isEqualTo(200);
        List<String> filas = new java.util.ArrayList<>();
        leer(resultado).forEach(e -> filas.add(e.get("fecha").asText() + " "
                + (e.get("hora").isNull() ? "null" : e.get("hora").asText()) + " " + e.get("titulo").asText()));
        return filas;
    }

    private static void assertEstado(JsonNode json, String estado, String email, boolean envio, boolean lectura) {
        assertThat(json.path("estado").asText()).isEqualTo(estado);
        assertThat(json.get("email").asText(null)).isEqualTo(email);
        assertThat(json.get("envioActivo").asBoolean()).as("envioActivo").isEqualTo(envio);
        assertThat(json.get("lecturaActiva").asBoolean()).as("lecturaActiva").isEqualTo(lectura);
    }

    private void assertError(MvcResult resultado, int estado, String mensaje) throws Exception {
        assertThat(estado(resultado)).as(texto(resultado)).isEqualTo(estado);
        assertThat(leer(resultado).path("message").asText()).contains(mensaje);
    }
}
