package dev.vigia.backend.dto;

/** Lo que viene en null no cambia. */
public record GooglePreferenciasRequest(Boolean envioActivo, Boolean lecturaActiva) {
}
