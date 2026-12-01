package com.temk.chatbot.backend.dto;

import java.time.OffsetDateTime;

/**
 * Cita de la clienta tal como la devuelve la API interna.
 *
 * <p>Solo los campos que necesita el agente: sin contacto, notas ni datos de pago. Los instantes
 * llegan con offset explicito, igual que en disponibilidad.
 *
 * @param id identificador de la cita
 * @param serviceId servicio agendado
 * @param serviceName nombre del servicio tal como lo muestra el catalogo
 * @param price precio del servicio en la moneda del tenant
 * @param start inicio con offset explicito
 * @param end fin con offset explicito
 * @param status estado de la cita ({@code PENDIENTE_PAGO}, {@code CONFIRMADA}, ...)
 */
public record MyBookingDto(String id, String serviceId, String serviceName, Double price, OffsetDateTime start,
		OffsetDateTime end, String status) {
}
