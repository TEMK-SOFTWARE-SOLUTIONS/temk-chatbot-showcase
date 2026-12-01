package com.temk.chatbot.backend.dto;

/**
 * Cuerpo de {@code PATCH /api/internal/v1/bookings/{id}} (Fase 2).
 *
 * @param startTime nuevo instante con offset explicito, tal como lo devolvio la disponibilidad
 */
public record RescheduleBookingRequest(String startTime) {
}
