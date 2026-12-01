package com.temk.chatbot.backend.dto;

import java.util.List;

/**
 * Citas de la clienta del turno ({@code GET /api/internal/v1/me/bookings}, Fase 2).
 *
 * <p>El sujeto sale del turn token (ADR 0012): el canal anonimo recibe 403 y no se consulta ninguna
 * identidad por parametro. La zona horaria de la respuesta es la del tenant (C-02).
 *
 * @param timezone zona horaria del negocio (por ejemplo {@code America/Bogota})
 * @param bookings citas de la pagina
 * @param hasMore {@code true} si hay mas paginas por detras
 */
public record MyBookingsDto(String timezone, List<MyBookingDto> bookings, boolean hasMore) {
}
