package dev.vigia.backend.config;

import java.util.stream.Stream;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.StringUtils;

/**
 * Conexión con Google Calendar, con un cliente OAuth distinto del que usa el login. Las cuatro primeras salen de
 * variables de entorno; si falta alguna, la API levanta igual y el calendario de Google no está disponible. Las URLs
 * son configurables para que los tests hablen con un Google falso.
 */
@ConfigurationProperties("app.google-calendar")
public record GoogleCalendarProperties(String clientId, String clientSecret, String redirectUri, String tokenKey,
        @DefaultValue("https://accounts.google.com/o/oauth2/v2/auth") String authorizationUrl,
        @DefaultValue("https://oauth2.googleapis.com/token") String tokenUrl,
        @DefaultValue("https://oauth2.googleapis.com/revoke") String revokeUrl,
        @DefaultValue("https://www.googleapis.com/calendar/v3") String apiUrl) {

    public boolean completas() {
        return Stream.of(clientId, clientSecret, redirectUri, tokenKey).allMatch(StringUtils::hasText);
    }

    // El de un record mostraría el secreto y la clave.
    @Override
    public String toString() {
        return "GoogleCalendarProperties[completas=" + completas() + "]";
    }
}
