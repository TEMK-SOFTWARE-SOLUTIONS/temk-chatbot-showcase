package com.temk.chatbot.backend.dto.motionparts;

import java.util.List;

/**
 * Pagina de productos de la API interna de MotionParts.
 *
 * @param items productos de la pagina
 * @param page metadatos de paginacion
 */
public record ProductPageDto(List<ProductDto> items, PageInfo page) {
}
