package com.temk.chatbot.backend.dto;

/**
 * Respuesta de {@code POST /api/internal/v1/bookings/{id}/payment-link}.
 *
 * @param paymentUrl enlace firmado y de vida corta para pagar la cita
 */
public record PaymentLinkDto(String paymentUrl) {
}
