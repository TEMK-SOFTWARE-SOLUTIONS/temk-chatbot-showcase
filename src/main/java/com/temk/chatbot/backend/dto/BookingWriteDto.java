package com.temk.chatbot.backend.dto;

import java.time.OffsetDateTime;

/**
 * Cita devuelta por las escrituras de Fase 2 ({@code POST} y {@code PATCH/DELETE}).
 *
 * <p>Es la proyeccion del contrato: sin datos de contacto ni del pago. {@code paymentUrl} solo viene
 * al crear la cita (enlace firmado y de vida corta); en reprogramar y cancelar llega {@code null}.
 *
 * @param id identificador de la cita
 * @param serviceId servicio agendado
 * @param serviceName nombre del servicio
 * @param price precio del servicio
 * @param start inicio con offset explicito
 * @param end fin con offset explicito
 * @param status estado resultante ({@code PENDIENTE_PAGO}, {@code CANCELADA}, ...)
 * @param paymentUrl enlace de pago firmado (solo al crear)
 */
public record BookingWriteDto(String id, String serviceId, String serviceName, Double price, OffsetDateTime start,
		OffsetDateTime end, String status, String paymentUrl) {
}
