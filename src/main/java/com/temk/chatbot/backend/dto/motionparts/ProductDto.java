package com.temk.chatbot.backend.dto.motionparts;

import java.util.List;

/**
 * Producto tal como lo devuelve la API interna de MotionParts.
 *
 * <p>`price` es numerico y `formattedPrice` viene formateado por el backend: el agente copia el
 * segundo y no recalcula. `stock` es la cache de MAIA; `stockStatus` lo calcula el backend. El detalle
 * anade `compatibility`; la lista lo deja nulo.
 *
 * @param id identificador de Mongo
 * @param reference referencia unica (legible)
 * @param name nombre visible
 * @param description descripcion comercial
 * @param price precio numerico en COP
 * @param currency moneda (COP)
 * @param formattedPrice precio ya formateado por el backend
 * @param stock unidades en cache
 * @param stockStatus OUT_OF_STOCK, LOW_STOCK o IN_STOCK
 * @param mainImage imagen principal
 * @param gallery imagenes adicionales
 * @param model3dUrl modelo 3D, si existe
 * @param categoryIds categorias
 * @param subcategoryIds subcategorias
 * @param compatibleVehicleKeys claves de compatibilidad
 * @param active si el producto esta publicado
 * @param featured si esta destacado
 * @param compatibility compatibilidad estructurada (solo en el detalle)
 */
public record ProductDto(
		String id,
		String reference,
		String name,
		String description,
		Double price,
		String currency,
		String formattedPrice,
		Integer stock,
		String stockStatus,
		String mainImage,
		List<String> gallery,
		String model3dUrl,
		List<String> categoryIds,
		List<String> subcategoryIds,
		List<String> compatibleVehicleKeys,
		Boolean active,
		Boolean featured,
		CompatibilityRef compatibility) {

	/** Compatibilidad del detalle: ids y claves de vehiculos. */
	public record CompatibilityRef(List<String> vehicleIds, List<String> vehicleKeys) {
	}

}
