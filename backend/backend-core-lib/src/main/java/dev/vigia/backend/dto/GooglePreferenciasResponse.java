package dev.vigia.backend.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

/**
 * El estado después del cambio. {@code autorizacionUrl} viene solo si falta el permiso para leer los eventos: la
 * lectura queda apagada hasta que el usuario pase por esa página.
 */
public record GooglePreferenciasResponse(@JsonUnwrapped GoogleCalendarEstadoResponse estado, String autorizacionUrl) {

    // La URL lleva el state del usuario: que no quede en un log.
    @Override
    public String toString() {
        return "GooglePreferenciasResponse[" + estado + "]";
    }
}
