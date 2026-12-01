package com.temk.chatbot.backend.dto.motionparts;

import java.util.List;

/**
 * Vehiculo de la API interna de MotionParts (solo activos).
 *
 * @param id identificador del vehiculo
 * @param brand marca
 * @param model modelo
 * @param year anio
 * @param engine motor
 * @param fuel combustible
 * @param transmission transmision
 * @param version version
 * @param compatibilityKeys claves con las que se cruza la compatibilidad
 * @param active si el vehiculo esta activo
 */
public record VehicleDto(
		String id,
		String brand,
		String model,
		Integer year,
		String engine,
		String fuel,
		String transmission,
		String version,
		List<String> compatibilityKeys,
		Boolean active) {
}
