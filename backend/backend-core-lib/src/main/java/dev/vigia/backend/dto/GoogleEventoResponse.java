package dev.vigia.backend.dto;

import java.time.LocalDate;
import java.time.LocalTime;

import com.fasterxml.jackson.annotation.JsonFormat;

/** Un día de un evento personal de Google, en hora argentina. {@code hora} null: todo el día, o sigue de ayer. */
public record GoogleEventoResponse(String titulo, LocalDate fecha, @JsonFormat(pattern = "HH:mm") LocalTime hora) {

    // El título es personal: Spring MVC loguea las respuestas en DEBUG con su toString.
    @Override
    public String toString() {
        return "GoogleEventoResponse[" + fecha + "]";
    }
}
