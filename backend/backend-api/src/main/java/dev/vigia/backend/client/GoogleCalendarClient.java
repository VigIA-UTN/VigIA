package dev.vigia.backend.client;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.client.ClientHttpRequestFactories;
import org.springframework.boot.web.client.ClientHttpRequestFactorySettings;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import dev.vigia.backend.config.GoogleCalendarProperties;
import dev.vigia.backend.dto.GoogleEventoResponse;
import dev.vigia.backend.exception.GoogleCalendarException;

/**
 * Las llamadas a Google Calendar y a su OAuth. Todas pueden tardar hasta el timeout: no llamarlas dentro de una
 * transacción. Cualquier fallo sale como {@link GoogleCalendarException}.
 */
@Component
@EnableConfigurationProperties(GoogleCalendarProperties.class)
public class GoogleCalendarClient {

    /** Los eventos de VigIA no guardan zona: son hora argentina. */
    public static final ZoneId ZONA = ZoneId.of("America/Argentina/Buenos_Aires");

    private static final String PERMISO_CALENDARIO = "https://www.googleapis.com/auth/calendar.app.created";
    private static final String PERMISO_LECTURA = "https://www.googleapis.com/auth/calendar.events.readonly";

    private static final Duration TIMEOUT_CONEXION = Duration.ofSeconds(2);
    private static final Duration TIMEOUT_LECTURA = Duration.ofSeconds(10);

    // La API corre con 512 MB. Los topes acotan lo que ocupa cada lectura de eventos personales: el resultado, donde un
    // evento de un año son 366 ítems, y el JSON de cada página, que está entero en memoria.
    private static final int MAX_ITEMS = 5000;
    private static final int MAX_TITULO = 200;
    private static final int EVENTOS_POR_PAGINA = 250;

    private final GoogleCalendarProperties propiedades;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public GoogleCalendarClient(GoogleCalendarProperties propiedades, ObjectMapper objectMapper,
            RestClient.Builder restClientBuilder) {
        this.propiedades = propiedades;
        this.objectMapper = objectMapper;
        this.restClient = restClientBuilder
                .requestFactory(ClientHttpRequestFactories.get(ClientHttpRequestFactorySettings.DEFAULTS
                        .withConnectTimeout(TIMEOUT_CONEXION)
                        .withReadTimeout(TIMEOUT_LECTURA)))
                .build();
    }

    // ── OAuth ────────────────────────────────────────────────────────────────

    /** La página donde el usuario elige su cuenta y autoriza. {@code cuenta}: la que ya conectó, o null. */
    public String urlAutorizacion(String state, boolean conLectura, String cuenta) {
        Map<String, String> parametros = new LinkedHashMap<>();
        parametros.put("client_id", propiedades.clientId());
        parametros.put("redirect_uri", propiedades.redirectUri());
        parametros.put("response_type", "code");
        parametros.put("scope", "openid email " + PERMISO_CALENDARIO + (conLectura ? " " + PERMISO_LECTURA : ""));
        // offline y consent: sin los dos, Google no devuelve el refresh token al reconectar. select_account: en una
        // computadora compartida, que no siga de largo con la cuenta de otro.
        parametros.put("access_type", "offline");
        parametros.put("prompt", "consent select_account");
        parametros.put("include_granted_scopes", "true");
        parametros.put("state", state);
        if (cuenta != null) {
            parametros.put("login_hint", cuenta);
        }
        UriComponentsBuilder url = UriComponentsBuilder.fromUriString(propiedades.authorizationUrl());
        parametros.keySet().forEach(nombre -> url.queryParam(nombre, "{" + nombre + "}"));
        return url.encode().buildAndExpand(parametros).toUriString();
    }

    /**
     * Lo que el usuario autorizó de verdad: en la pantalla de Google puede destildar permisos. {@code refreshToken} es
     * null si Google no lo mandó.
     */
    public record Autorizacion(String email, String refreshToken, boolean calendario, boolean lectura) {

        @Override
        public String toString() {
            return "Autorizacion[calendario=" + calendario + ", lectura=" + lectura + "]";
        }
    }

    /** Canjea el código que trajo el usuario de Google. Sirve una sola vez. */
    public Autorizacion canjearCodigo(String code) {
        String operacion = "el canje del código";
        JsonNode respuesta = pedirToken(operacion, Map.of(
                "grant_type", "authorization_code",
                "code", code,
                "redirect_uri", propiedades.redirectUri()));
        List<String> permisos = List.of(respuesta.path("scope").asText().split(" "));
        return new Autorizacion(emailDe(obligatorio(respuesta, "id_token", operacion), operacion),
                respuesta.path("refresh_token").asText(null),
                permisos.contains(PERMISO_CALENDARIO), permisos.contains(PERMISO_LECTURA));
    }

    /** Un access token nuevo. Dura una hora y no se guarda. */
    public String renovarAccessToken(String refreshToken) {
        String operacion = "la renovación del token";
        return obligatorio(pedirToken(operacion, Map.of("grant_type", "refresh_token", "refresh_token", refreshToken)),
                "access_token", operacion);
    }

    /** Quita a VigIA el acceso a la cuenta de Google. */
    public void revocar(String refreshToken) {
        llamar("la revocación del token",
                () -> formulario(propiedades.revokeUrl(), Map.of("token", refreshToken)).retrieve().toBodilessEntity());
    }

    private JsonNode pedirToken(String operacion, Map<String, String> parametros) {
        Map<String, String> todos = new HashMap<>(parametros);
        todos.put("client_id", propiedades.clientId());
        todos.put("client_secret", propiedades.clientSecret());
        return json(operacion, formulario(propiedades.tokenUrl(), todos));
    }

    private RestClient.RequestHeadersSpec<?> formulario(String url, Map<String, String> parametros) {
        // En bytes: RestClient loguea en DEBUG el toString del cuerpo, y acá van el código, los tokens y el secreto.
        byte[] cuerpo = parametros.entrySet().stream()
                .map(p -> p.getKey() + "=" + URLEncoder.encode(p.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"))
                .getBytes(StandardCharsets.UTF_8);
        return restClient.post().uri(url).contentType(MediaType.APPLICATION_FORM_URLENCODED).body(cuerpo);
    }

    /** El id_token es un JWT. No hace falta verificar la firma: lo acaba de mandar Google por TLS. */
    private String emailDe(String idToken, String operacion) {
        try {
            byte[] datos = Base64.getUrlDecoder().decode(idToken.split("\\.")[1]);
            return obligatorio(objectMapper.readTree(datos), "email", operacion);
        } catch (IOException | IllegalArgumentException | ArrayIndexOutOfBoundsException e) {
            throw new GoogleCalendarException(operacion, 200, "id_token inválido");
        }
    }

    // ── Calendarios y eventos ────────────────────────────────────────────────

    /** Lo que va a Google de un evento de VigIA. {@code hora} null: todo el día. */
    public record DatosEvento(Long id, String titulo, String lugar, String descripcion, LocalDate fecha,
            LocalTime hora) {
    }

    /** Crea un calendario en la cuenta del usuario y devuelve su id. */
    public String crearCalendario(String accessToken, String nombre) {
        String operacion = "la creación de un calendario";
        ObjectNode calendario = objectMapper.createObjectNode().put("summary", nombre).put("timeZone", ZONA.getId());
        return obligatorio(json(operacion, conCuerpo(HttpMethod.POST, accessToken, calendario, "/calendars")), "id",
                operacion);
    }

    /** Borra un calendario creado por VigIA. Si el usuario ya lo había borrado en Google, no hace nada. */
    public void eliminarCalendario(String accessToken, String calendarId) {
        eliminar("el borrado de un calendario", accessToken, "/calendars/{id}", calendarId);
    }

    /** Falla con 409 si el evento ya está, o estuvo, en ese calendario. */
    public void insertarEvento(String accessToken, String calendarId, DatosEvento evento) {
        llamar("el alta de un evento", () -> conCuerpo(HttpMethod.POST, accessToken, cuerpo(evento),
                "/calendars/{id}/events", calendarId).retrieve().toBodilessEntity());
    }

    /** Reemplaza el evento entero: lo que no va en el cuerpo se borra. Si se había borrado en Google, vuelve. */
    public void actualizarEvento(String accessToken, String calendarId, DatosEvento evento) {
        llamar("la edición de un evento", () -> conCuerpo(HttpMethod.PUT, accessToken, cuerpo(evento),
                "/calendars/{id}/events/{evento}", calendarId, idEnGoogle(evento.id())).retrieve().toBodilessEntity());
    }

    /** Si el evento ya no estaba, no hace nada. */
    public void eliminarEvento(String accessToken, String calendarId, Long eventoId) {
        eliminar("el borrado de un evento", accessToken, "/calendars/{id}/events/{evento}", calendarId,
                idEnGoogle(eventoId));
    }

    /** Sale del nuestro: así, repetir un alta da 409 en vez de duplicar. Google admite de la a a la v y números. */
    private static String idEnGoogle(Long eventoId) {
        return "vigia" + eventoId;
    }

    private ObjectNode cuerpo(DatosEvento evento) {
        ObjectNode cuerpo = objectMapper.createObjectNode()
                .put("id", idEnGoogle(evento.id()))
                // Trae de vuelta uno que se había borrado en Google.
                .put("status", "confirmed")
                .put("summary", evento.titulo())
                .put("location", evento.lugar())
                // Google la muestra como HTML: sin esto, "menos de <300 kg" se cortaría y se podrían disfrazar links.
                .put("description", evento.descripcion() == null ? null
                        : evento.descripcion().replace("&", "&amp;").replace("<", "&lt;"));
        if (evento.hora() == null) {
            // El fin no se incluye: uno de un día termina al día siguiente.
            cuerpo.putObject("start").put("date", evento.fecha().toString());
            cuerpo.putObject("end").put("date", evento.fecha().plusDays(1).toString());
        } else {
            LocalDateTime inicio = evento.fecha().atTime(evento.hora());
            momento(cuerpo.putObject("start"), inicio);
            momento(cuerpo.putObject("end"), inicio.plusHours(1));
        }
        return cuerpo;
    }

    private static void momento(ObjectNode nodo, LocalDateTime momento) {
        nodo.put("dateTime", DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(momento)).put("timeZone", ZONA.getId());
    }

    private RestClient.RequestHeadersSpec<?> conCuerpo(HttpMethod metodo, String accessToken, ObjectNode cuerpo,
            String ruta, Object... valores) {
        // En bytes, como en formulario: los textos del evento tampoco van a los logs.
        return restClient.method(metodo)
                .uri(propiedades.apiUrl() + ruta, valores)
                .headers(headers -> headers.setBearerAuth(accessToken))
                .contentType(MediaType.APPLICATION_JSON)
                .body(cuerpo.toString().getBytes(StandardCharsets.UTF_8));
    }

    private void eliminar(String operacion, String accessToken, String ruta, Object... valores) {
        try {
            llamar(operacion, () -> restClient.delete()
                    .uri(propiedades.apiUrl() + ruta, valores)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .retrieve()
                    .toBodilessEntity());
        } catch (GoogleCalendarException e) {
            if (!e.esInexistente()) {
                throw e;
            }
        }
    }

    /**
     * Los eventos del calendario principal entre {@code desde} y {@code hasta}, incluidos, por fecha y hora. Uno de
     * varios días viene como un ítem por día. Si pasan de {@link #MAX_ITEMS}, faltan los que empiezan más tarde.
     */
    public List<GoogleEventoResponse> eventosPersonales(String accessToken, LocalDate desde, LocalDate hasta) {
        List<GoogleEventoResponse> eventos = new ArrayList<>();
        String pagina = null;
        do {
            // eventTypes: sin cumpleaños, lugares de trabajo ni tiempo de concentración.
            // fields: que Google no mande descripciones, invitados ni nada que no se muestra.
            String url = propiedades.apiUrl() + "/calendars/primary/events?singleEvents=true&orderBy=startTime"
                    + "&maxResults=" + EVENTOS_POR_PAGINA
                    + "&eventTypes=default&eventTypes=outOfOffice&eventTypes=fromGmail"
                    + "&timeZone={zona}&timeMin={min}&timeMax={max}&fields=nextPageToken,items(status,summary,start,end)"
                    + (pagina == null ? "" : "&pageToken={pagina}");
            Object[] valores = { ZONA, inicioDelDia(desde), inicioDelDia(hasta.plusDays(1)), pagina };
            JsonNode respuesta = json("la lectura de eventos", restClient.get()
                    .uri(url, valores)
                    .headers(headers -> headers.setBearerAuth(accessToken)));
            respuesta.path("items").forEach(evento -> agregarPorDia(evento, desde, hasta, eventos));
            pagina = respuesta.path("nextPageToken").asText(null);
        } while (pagina != null && eventos.size() < MAX_ITEMS);
        eventos.sort(Comparator.comparing(GoogleEventoResponse::fecha)
                .thenComparing(GoogleEventoResponse::hora, Comparator.nullsFirst(Comparator.naturalOrder())));
        return eventos;
    }

    private static String inicioDelDia(LocalDate dia) {
        return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(dia.atStartOfDay(ZONA));
    }

    private static void agregarPorDia(JsonNode evento, LocalDate desde, LocalDate hasta,
            List<GoogleEventoResponse> eventos) {
        if (evento.path("status").asText().equals("cancelled")) {
            return;
        }
        LocalDate primero;
        LocalDate ultimo;
        LocalTime hora = null;
        if (evento.path("start").has("date")) {
            primero = LocalDate.parse(evento.path("start").path("date").asText());
            // En los de todo el día, el fin es el día siguiente al último.
            ultimo = LocalDate.parse(evento.path("end").path("date").asText()).minusDays(1);
        } else {
            ZonedDateTime inicio = enArgentina(evento.path("start"));
            primero = inicio.toLocalDate();
            hora = inicio.toLocalTime();
            // Uno que termina a las 00:00 no ocupa ese día.
            ultimo = enArgentina(evento.path("end")).minusNanos(1).toLocalDate();
        }
        // Un evento sin duración puede terminar "antes" de empezar por lo que se restó.
        ultimo = ultimo.isBefore(primero) ? primero : ultimo;
        // Google no manda el título si no lo tiene o si es privado.
        String titulo = recortar(evento.path("summary").asText());
        for (LocalDate dia = primero.isBefore(desde) ? desde : primero;
                !dia.isAfter(ultimo) && !dia.isAfter(hasta) && eventos.size() < MAX_ITEMS;
                dia = dia.plusDays(1)) {
            eventos.add(new GoogleEventoResponse(titulo.isBlank() ? "(Sin título)" : titulo, dia,
                    dia.equals(primero) ? hora : null));
        }
    }

    /** Sin partir un emoji al medio: Jackson no puede escribir una mitad. */
    private static String recortar(String titulo) {
        if (titulo.length() <= MAX_TITULO) {
            return titulo;
        }
        int corte = Character.isHighSurrogate(titulo.charAt(MAX_TITULO - 1)) ? MAX_TITULO - 1 : MAX_TITULO;
        return titulo.substring(0, corte) + "…";
    }

    private static ZonedDateTime enArgentina(JsonNode momento) {
        return OffsetDateTime.parse(momento.path("dateTime").asText()).atZoneSameInstant(ZONA);
    }

    // ── Respuestas y errores ─────────────────────────────────────────────────

    private JsonNode json(String operacion, RestClient.RequestHeadersSpec<?> pedido) {
        JsonNode cuerpo = llamar(operacion, () -> pedido.retrieve().body(JsonNode.class));
        return cuerpo == null ? MissingNode.getInstance() : cuerpo;
    }

    private <T> T llamar(String operacion, Supplier<T> llamada) {
        try {
            return llamada.get();
        } catch (RestClientResponseException e) {
            throw new GoogleCalendarException(operacion, e.getStatusCode().value(), motivo(e));
        } catch (RestClientException e) {
            throw new GoogleCalendarException(operacion, null, e.getMostSpecificCause().getClass().getSimpleName());
        }
    }

    /**
     * El código de error, que viene en {@code error} (OAuth) o en {@code error.errors[0].reason} (Calendar). Nada más
     * del cuerpo sale de acá.
     */
    private String motivo(RestClientResponseException e) {
        try {
            JsonNode error = objectMapper.readTree(e.getResponseBodyAsByteArray()).path("error");
            String motivo = error.isTextual() ? error.asText()
                    : error.path("errors").path(0).path("reason").asText();
            return motivo.matches("[A-Za-z_]{1,60}") ? motivo : null;
        } catch (IOException sinJson) {
            return null;
        }
    }

    private static String obligatorio(JsonNode respuesta, String campo, String operacion) {
        String valor = respuesta.path(campo).asText();
        if (valor.isBlank()) {
            throw new GoogleCalendarException(operacion, 200, "falta " + campo);
        }
        return valor;
    }
}
