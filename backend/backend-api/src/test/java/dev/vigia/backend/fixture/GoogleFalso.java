package dev.vigia.backend.fixture;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Predicate;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Google (OAuth y Calendar) simulado en un servidor HTTP local: la API le habla con su cliente real, y cada test decide
 * qué contesta cada ruta ("POST /token") y revisa qué recibió. Una ruta sin respuesta cargada da 501, salvo las de
 * crear, editar y borrar calendarios y eventos, que funcionan en memoria como en Google: lo que quedó en cada cuenta se
 * ve en {@link #calendarios}. La cuenta sale del access token, "access-" + cuenta.
 */
public final class GoogleFalso {

    /**
     * Un pedido recibido. {@code parametros}: los de la URL y los del formulario, decodificados; uno repetido, separado
     * por comas. {@code json}: el cuerpo, si vino en JSON.
     */
    public record Pedido(String metodo, String ruta, Map<String, String> parametros, String authorization,
            JsonNode json) {
    }

    public record Respuesta(int status, String json) {
    }

    /** {@code eventos}: por id, también los borrados, que en Google quedan con status "cancelled" y no liberan el id. */
    public record Calendario(String id, String cuenta, String nombre, String zona, Map<String, JsonNode> eventos) {

        public List<JsonNode> vigentes() {
            return eventos.values().stream().filter(evento -> !cancelado(evento)).toList();
        }
    }

    private static final String CALENDARIOS = "/calendar/v3/calendars";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final HttpServer servidor;
    private final Map<String, Function<Pedido, Respuesta>> respuestas = new ConcurrentHashMap<>();
    private final List<Pedido> pedidos = new CopyOnWriteArrayList<>();
    private final Map<String, Calendario> calendarios = new ConcurrentHashMap<>();
    private final AtomicInteger calendariosCreados = new AtomicInteger();
    private volatile Runnable alRecibir = () -> { };
    private volatile Function<Pedido, Respuesta> interceptor = pedido -> null;
    private volatile Predicate<Pedido> respuestaPerdida = pedido -> false;
    private volatile boolean caido;

    public GoogleFalso() {
        try {
            servidor = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        servidor.createContext("/", this::atender);
        // Varios hilos: mientras contesta un pedido, un test puede hacer que la API mande otro.
        servidor.setExecutor(Executors.newCachedThreadPool(tarea -> {
            Thread hilo = new Thread(tarea, "google-falso");
            hilo.setDaemon(true);
            return hilo;
        }));
        servidor.start();
    }

    public String url() {
        return "http://localhost:" + servidor.getAddress().getPort();
    }

    /** Olvida todo lo anterior. {@code alRecibir} corre al recibir cada pedido, mientras la API espera. */
    public void reiniciar(Runnable alRecibir) {
        respuestas.clear();
        pedidos.clear();
        calendarios.clear();
        andar();
        this.alRecibir = alRecibir;
    }

    public void responder(String metodoYRuta, int status, String json) {
        responder(metodoYRuta, pedido -> new Respuesta(status, json));
    }

    public void responder(String metodoYRuta, Function<Pedido, Respuesta> respuesta) {
        respuestas.put(metodoYRuta, respuesta);
    }

    /** Contesta esto en vez de atender el pedido. Con null, el pedido sigue su curso. */
    public void interceptar(Function<Pedido, Respuesta> interceptor) {
        this.interceptor = interceptor;
    }

    /** Desde ahora hace lo que le piden en esos pedidos, pero corta la conexión sin contestar. */
    public void perderRespuesta(Predicate<Pedido> respuestaPerdida) {
        this.respuestaPerdida = respuestaPerdida;
    }

    /** Desde ahora corta la conexión sin contestar. */
    public void caer() {
        caido = true;
    }

    /** Desde ahora vuelve a atender bien. */
    public void andar() {
        caido = false;
        interceptor = pedido -> null;
        respuestaPerdida = pedido -> false;
    }

    public List<Pedido> pedidos() {
        return List.copyOf(pedidos);
    }

    public List<Pedido> pedidos(String metodoYRuta) {
        return pedidos.stream().filter(p -> (p.metodo() + " " + p.ruta()).equals(metodoYRuta)).toList();
    }

    /** Los calendarios que tiene hoy la cuenta, además del principal. */
    public List<Calendario> calendarios(String cuenta) {
        return calendarios.values().stream().filter(c -> c.cuenta().equals(cuenta)).toList();
    }

    /** El usuario borra un calendario desde Google. */
    public void borrarCalendario(Calendario calendario) {
        calendarios.remove(calendario.id());
    }

    private void atender(HttpExchange intercambio) throws IOException {
        try (intercambio) {
            Map<String, String> parametros = new HashMap<>();
            leer(intercambio.getRequestURI().getRawQuery(), parametros);
            byte[] cuerpo = intercambio.getRequestBody().readAllBytes();
            String tipo = intercambio.getRequestHeaders().getFirst("Content-Type");
            JsonNode json = null;
            if (tipo != null && tipo.startsWith("application/x-www-form-urlencoded")) {
                leer(new String(cuerpo, StandardCharsets.UTF_8), parametros);
            } else if (tipo != null && tipo.startsWith("application/json")) {
                json = JSON.readTree(cuerpo);
            }
            Pedido pedido = new Pedido(intercambio.getRequestMethod(), intercambio.getRequestURI().getPath(), parametros,
                    intercambio.getRequestHeaders().getFirst("Authorization"), json);
            pedidos.add(pedido);
            alRecibir.run();
            if (caido) {
                return;
            }
            Respuesta respuesta = contestar(pedido);
            if (respuestaPerdida.test(pedido)) {
                return;
            }
            byte[] contenido = respuesta.json().getBytes(StandardCharsets.UTF_8);
            intercambio.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
            intercambio.sendResponseHeaders(respuesta.status(), contenido.length == 0 ? -1 : contenido.length);
            intercambio.getResponseBody().write(contenido);
        }
    }

    private Respuesta contestar(Pedido pedido) {
        Respuesta interceptada = interceptor.apply(pedido);
        if (interceptada != null) {
            return interceptada;
        }
        Function<Pedido, Respuesta> cargada = respuestas.get(pedido.metodo() + " " + pedido.ruta());
        if (cargada != null) {
            return cargada.apply(pedido);
        }
        return pedido.ruta().startsWith(CALENDARIOS) ? atenderCalendarios(pedido) : new Respuesta(501, "{}");
    }

    // ── Calendarios en memoria ───────────────────────────────────────────────

    /** /calendars, /calendars/{id}, /calendars/{id}/events y /calendars/{id}/events/{evento}. */
    private synchronized Respuesta atenderCalendarios(Pedido pedido) {
        String cuenta = pedido.authorization().replace("Bearer access-", "");
        String[] partes = pedido.ruta().substring(CALENDARIOS.length()).split("/");
        String operacion = pedido.metodo() + " " + partes.length;
        if (operacion.equals("POST 1")) {
            String id = "c" + calendariosCreados.incrementAndGet() + "@group.calendar.google.com";
            calendarios.put(id, new Calendario(id, cuenta, pedido.json().path("summary").asText(),
                    pedido.json().path("timeZone").asText(), new ConcurrentHashMap<>()));
            return new Respuesta(200, "{\"id\":\"" + id + "\"}");
        }
        Calendario calendario = partes.length > 1 ? calendarios.get(partes[1]) : null;
        if (calendario == null || !calendario.cuenta().equals(cuenta)) {
            return error(404, "notFound");
        }
        return switch (operacion) {
            case "DELETE 2" -> {
                calendarios.remove(calendario.id());
                yield new Respuesta(204, "");
            }
            case "POST 3" -> {
                String id = pedido.json().path("id").asText();
                if (!esValido(pedido.json()) || !id.matches("[a-v0-9]{5,1024}")) {
                    yield error(400, "invalid");
                }
                yield calendario.eventos().putIfAbsent(id, sinNulos(pedido.json())) == null
                        ? new Respuesta(200, "{}") : error(409, "duplicate");
            }
            case "PUT 4" -> {
                if (!calendario.eventos().containsKey(partes[3])) {
                    yield error(404, "notFound");
                }
                if (!esValido(pedido.json())) {
                    yield error(400, "invalid");
                }
                // Reemplaza el evento entero, y con status "confirmed" vuelve uno borrado.
                calendario.eventos().put(partes[3], sinNulos(pedido.json()));
                yield new Respuesta(200, "{}");
            }
            case "DELETE 4" -> {
                JsonNode evento = calendario.eventos().get(partes[3]);
                if (evento == null) {
                    yield error(404, "notFound");
                }
                if (cancelado(evento)) {
                    yield error(410, "deleted");
                }
                ((ObjectNode) evento).put("status", "cancelled");
                yield new Respuesta(204, "");
            }
            default -> new Respuesta(501, "{}");
        };
    }

    public static Respuesta error(int status, String motivo) {
        return new Respuesta(status, "{\"error\":{\"code\":" + status + ",\"errors\":[{\"domain\":\"calendar\","
                + "\"reason\":\"" + motivo + "\"}]}}");
    }

    private static boolean cancelado(JsonNode evento) {
        return evento.path("status").asText().equals("cancelled");
    }

    /** Google exige que inicio y fin sean los dos fechas o los dos fecha y hora, y que el fin sea posterior. */
    private static boolean esValido(JsonNode evento) {
        JsonNode inicio = evento.path("start");
        JsonNode fin = evento.path("end");
        if (inicio.hasNonNull("date") && fin.hasNonNull("date")) {
            return !inicio.hasNonNull("dateTime") && !fin.hasNonNull("dateTime")
                    && LocalDate.parse(fin.get("date").asText()).isAfter(LocalDate.parse(inicio.get("date").asText()));
        }
        return !inicio.hasNonNull("date") && !fin.hasNonNull("date")
                && inicio.hasNonNull("timeZone") && fin.hasNonNull("timeZone")
                && LocalDateTime.parse(fin.path("dateTime").asText())
                        .isAfter(LocalDateTime.parse(inicio.path("dateTime").asText()));
    }

    private static JsonNode sinNulos(JsonNode evento) {
        ObjectNode copia = evento.deepCopy();
        copia.properties().removeIf(campo -> campo.getValue().isNull());
        return copia;
    }

    private static void leer(String codificados, Map<String, String> parametros) {
        if (codificados == null || codificados.isEmpty()) {
            return;
        }
        for (String par : codificados.split("&")) {
            String[] partes = par.split("=", 2);
            parametros.merge(URLDecoder.decode(partes[0], StandardCharsets.UTF_8),
                    URLDecoder.decode(partes[1], StandardCharsets.UTF_8), (uno, otro) -> uno + "," + otro);
        }
    }
}
