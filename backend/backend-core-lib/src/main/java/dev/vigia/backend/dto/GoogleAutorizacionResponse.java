package dev.vigia.backend.dto;

/** La página de Google adonde mandar al usuario. */
public record GoogleAutorizacionResponse(String url) {

    // La URL lleva el state del usuario: que no quede en un log.
    @Override
    public String toString() {
        return "GoogleAutorizacionResponse[]";
    }
}
