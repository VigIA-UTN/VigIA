package dev.vigia.backend.exception;

import java.util.List;

import lombok.Getter;

/**
 * Falló una llamada a Google. No lleva como causa el error de RestClient, porque su mensaje incluye el cuerpo de la
 * respuesta, que puede traer tokens o datos personales.
 */
@Getter
public class GoogleCalendarException extends RuntimeException {

    /** El motivo con que Google rechaza un refresh token vencido o revocado, y también un código ya usado. */
    public static final String INVALID_GRANT = "invalid_grant";

    /** El status HTTP que devolvió Google; null si no llegó a contestar. */
    private final Integer status;

    /** El código de error de Google (invalid_grant, rateLimitExceeded...); null si no vino. */
    private final String motivo;

    public GoogleCalendarException(String operacion, Integer status, String motivo) {
        super("Google Calendar: falló " + operacion + " (status " + status + ", motivo " + motivo + ")");
        this.status = status;
        this.motivo = motivo;
    }

    public boolean esPermisoVencido() {
        return INVALID_GRANT.equals(motivo);
    }

    /** Lo pedido no está en Google: nunca existió o ya se borró. */
    public boolean esInexistente() {
        return esStatus(404) || esStatus(410);
    }

    /** El access token no lleva el permiso para crear calendarios. Solo lo arregla el usuario, volviendo a conectar. */
    public boolean esFaltaDePermiso() {
        return esStatus(403) && "insufficientPermissions".equals(motivo);
    }

    /**
     * Google rechazó el contenido del pedido, y repetirlo daría lo mismo. No entran los que hablan del acceso, de la
     * cuota, de la configuración del proyecto (401, 403, 429) o de una demora (408).
     */
    public boolean esRechazo() {
        return status != null && status >= 400 && status < 500 && !List.of(401, 403, 408, 429).contains(status);
    }

    public boolean esStatus(int codigo) {
        return status != null && status == codigo;
    }
}
