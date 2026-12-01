package com.temk.chatbot.backend.dto;

/**
 * Cuerpo de {@code POST /api/internal/v1/bookings} (Fase 2). No lleva identidad: el sujeto sale del
 * turn token (ADR 0012).
 *
 * @param serviceId servicio a agendar (id del catalogo)
 * @param startTime instante con offset explicito, tal como lo devolvio la disponibilidad
 */
public record CreateBookingRequest(String serviceId, String startTime) {
}
