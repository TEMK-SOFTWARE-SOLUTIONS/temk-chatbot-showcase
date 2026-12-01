package com.temk.chatbot.backend.dto.motionparts;

import java.util.List;

/**
 * Compatibilidad estructurada de un producto (no texto libre).
 *
 * @param productId identificador del producto
 * @param vehicleIds ids de vehiculos compatibles
 * @param vehicleKeys claves de compatibilidad
 * @param vehicles vehiculos activos existentes (puede ser vacio)
 */
public record CompatibilityDto(
		String productId,
		List<String> vehicleIds,
		List<String> vehicleKeys,
		List<VehicleDto> vehicles) {
}
