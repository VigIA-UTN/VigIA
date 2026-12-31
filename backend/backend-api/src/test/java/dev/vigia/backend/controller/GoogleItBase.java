package dev.vigia.backend.controller;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import dev.vigia.backend.fixture.GoogleFalso;
import dev.vigia.backend.fixture.GoogleFalso.Respuesta;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

import static org.assertj.core.api.Assertions.assertThat;

/** Base de los IT con Google Calendar configurado, contra un Google simulado que empieza vacío en cada test. */
abstract class GoogleItBase extends SeguridadItBase {

    protected static final String CALENDARIO = "https://www.googleapis.com/auth/calendar.app.created";
    protected static final String LECTURA = "https://www.googleapis.com/auth/calendar.events.readonly";
    protected static final String SECRETO_CLIENTE = "secreto-del-cliente";
    protected static final String CLAVE_TOKENS =
            Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));
    protected static final String INVALID_GRANT =
            "{\"error\":\"invalid_grant\",\"error_description\":\"Bad Request\"}";

    protected static final GoogleFalso GOOGLE = new GoogleFalso();

    @DynamicPropertySource
    static void configurarGoogle(DynamicPropertyRegistry registry) {
        registry.add("app.google-calendar.client-id", () -> "id-del-cliente");
        registry.add("app.google-calendar.client-secret", () -> SECRETO_CLIENTE);
        registry.add("app.google-calendar.redirect-uri", () -> "http://localhost:5173/calendario/google");
        registry.add("app.google-calendar.token-key", () -> CLAVE_TOKENS);
        registry.add("app.google-calendar.authorization-url", () -> GOOGLE.url() + "/autorizar");
        registry.add("app.google-calendar.token-url", () -> GOOGLE.url() + "/token");
        registry.add("app.google-calendar.revoke-url", () -> GOOGLE.url() + "/revoke");
        registry.add("app.google-calendar.api-url", () -> GOOGLE.url() + "/calendar/v3");
    }

    @Autowired
    private DataSource baseDeDatos;

    protected final AtomicInteger conexionesDuranteGoogle = new AtomicInteger();

    /** Lo que el usuario tilda en la pantalla de Google, además de openid y email. */
    protected String permisosDados;
    protected String cuentaDeGoogle;

    @BeforeEach
    void prepararGoogle() throws Exception {
        HikariPoolMXBean pool = baseDeDatos.unwrap(HikariDataSource.class).getHikariPoolMXBean();
        conexionesDuranteGoogle.set(0);
        GOOGLE.reiniciar(() -> conexionesDuranteGoogle.accumulateAndGet(pool.getActiveConnections(), Math::max));
        permisosDados = CALENDARIO;
        cuentaDeGoogle = "persona@gmail.com";
        // El código "x" da el refresh token "refresh-x", y ese, el access token "access-x".
        GOOGLE.responder("POST /token", pedido -> new Respuesta(200,
                pedido.parametros().get("grant_type").equals("authorization_code")
                        ? canje("refresh-" + pedido.parametros().get("code"))
                        : "{\"access_token\":\"" + pedido.parametros().get("refresh_token").replace("refresh", "access")
                                + "\",\"expires_in\":3599}"));
        GOOGLE.responder("POST /revoke", 200, "{}");
    }

    @AfterEach
    void ningunaConexionTomadaMientrasContestaGoogle() {
        assertThat(conexionesDuranteGoogle).as("conexiones a la base tomadas durante una llamada a Google").hasValue(0);
    }

    protected String canje(String refreshToken) {
        String datos = "{\"email\":\"" + cuentaDeGoogle + "\",\"sub\":\"1\"}";
        String idToken = "e30." + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(datos.getBytes(StandardCharsets.UTF_8)) + ".firma";
        return "{\"access_token\":\"access-del-canje\",\"token_type\":\"Bearer\",\"id_token\":\"" + idToken + "\","
                + "\"scope\":\"openid https://www.googleapis.com/auth/userinfo.email " + permisosDados + "\""
                + (refreshToken == null ? "" : ",\"refresh_token\":\"" + refreshToken + "\"") + "}";
    }

    protected MvcResult pedir(String metodo, String ruta, String clave, Object cuerpo) throws Exception {
        return pedirApi(metodo, "/google-calendar" + ruta, clave, cuerpo);
    }

    protected MvcResult pedirApi(String metodo, String ruta, String clave, Object cuerpo) throws Exception {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders
                .request(HttpMethod.valueOf(metodo), "/api/v1" + ruta).header("Authorization", bearer(clave));
        return mockMvc.perform(cuerpo == null ? request
                : request.contentType(MediaType.APPLICATION_JSON).content(json(cuerpo))).andReturn();
    }

    protected String autorizacion(String clave) throws Exception {
        return leer(pedir("POST", "/autorizacion", clave, Map.of())).get("url").asText();
    }

    protected String stateDe(String clave) throws Exception {
        return parametros(autorizacion(clave)).get("state");
    }

    protected MvcResult conectar(String clave, String code) throws Exception {
        return conectarCon(clave, code, stateDe(clave));
    }

    protected MvcResult conectarCon(String clave, String code, String state) throws Exception {
        return pedir("POST", "/conexion", clave, Map.of("code", code, "state", state));
    }

    protected static Map<String, String> parametros(String url) {
        return UriComponentsBuilder.fromUriString(url).build(true).getQueryParams().toSingleValueMap().entrySet()
                .stream().collect(Collectors.toMap(Map.Entry::getKey,
                        e -> UriUtils.decode(e.getValue(), StandardCharsets.UTF_8)));
    }

    protected static int estado(MvcResult resultado) {
        return resultado.getResponse().getStatus();
    }

    protected static String texto(MvcResult resultado) throws Exception {
        return resultado.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
