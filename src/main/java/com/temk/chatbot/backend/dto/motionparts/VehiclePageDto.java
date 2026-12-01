package com.temk.chatbot.backend.dto.motionparts;

import java.util.List;

/**
 * Pagina de vehiculos de la API interna de MotionParts.
 *
 * @param items vehiculos de la pagina
 * @param page metadatos de paginacion
 */
public record VehiclePageDto(List<VehicleDto> items, PageInfo page) {
}
