package dev.vigia.backend.dto;

/** La conexión del usuario con su Google Calendar. {@code email} es la cuenta de Google; null si no hay conexión. */
public record GoogleCalendarEstadoResponse(Estado estado, String email, boolean envioActivo, boolean lecturaActiva) {

    /** NO_DISPONIBLE: el servidor no tiene configurado Google Calendar. */
    public enum Estado {
        NO_DISPONIBLE, DESCONECTADO, CONECTADO, RECONECTAR
    }

    public static GoogleCalendarEstadoResponse sinConexion(Estado estado) {
        return new GoogleCalendarEstadoResponse(estado, null, false, false);
    }
}
