package com.temk.chatbot.backend.dto.motionparts;

/**
 * Stock de un producto en la API interna de MotionParts.
 *
 * <p>`source` es siempre {@code MAIA_CACHE} y `asOf` es el instante de lectura con offset: el stock
 * local es cache del ERP, no una promesa de disponibilidad exacta.
 *
 * @param productId identificador del producto
 * @param reference referencia unica
 * @param stock unidades en cache
 * @param stockStatus OUT_OF_STOCK, LOW_STOCK o IN_STOCK
 * @param source origen del dato (MAIA_CACHE)
 * @param asOf instante ISO-8601 con offset
 */
public record StockDto(
		String productId,
		String reference,
		Integer stock,
		String stockStatus,
		String source,
		String asOf) {
}
