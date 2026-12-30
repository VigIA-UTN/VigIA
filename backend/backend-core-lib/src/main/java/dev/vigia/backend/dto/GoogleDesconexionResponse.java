package dev.vigia.backend.dto;

/** {@code calendariosEliminados} en false: puede haber quedado un calendario de VigIA en la cuenta de Google. */
public record GoogleDesconexionResponse(boolean calendariosEliminados) {
}
