package dev.vigia.backend.dto;

import jakarta.validation.constraints.NotBlank;

/** Lo que Google agrega a la URL de vuelta cuando el usuario autoriza. */
public record GoogleConexionRequest(@NotBlank(message = "Falta el código de Google") String code,
        @NotBlank(message = "Falta el state de Google") String state) {

    // Spring MVC loguea el cuerpo de cada pedido en DEBUG con su toString.
    @Override
    public String toString() {
        return "GoogleConexionRequest[]";
    }
}
