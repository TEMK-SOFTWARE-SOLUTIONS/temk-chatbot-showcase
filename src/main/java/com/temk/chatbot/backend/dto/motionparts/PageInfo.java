package com.temk.chatbot.backend.dto.motionparts;

/**
 * Metadatos de paginacion de la API interna de MotionParts (0-based).
 *
 * @param number numero de pagina (0 = primera)
 * @param size tamano de pagina
 * @param totalItems total de elementos
 * @param totalPages total de paginas
 * @param hasNext si hay pagina siguiente
 */
public record PageInfo(int number, int size, long totalItems, int totalPages, boolean hasNext) {
}
