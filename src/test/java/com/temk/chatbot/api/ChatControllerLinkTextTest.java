package com.temk.chatbot.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.temk.chatbot.tools.SuggestedLinkCollector;

/**
 * Corrige los marcadores de enlace que el modelo puede escribir en lugar de la URL real (E2E de
 * WhatsApp, 2026-11-05). La URL la decide la herramienta (R12); el codigo sustituye el marcador solo si
 * el enlace se recogio en el turno.
 */
class ChatControllerLinkTextTest {

	@Test
	@DisplayName("sustituye [enlaceAgendar] por la URL real de la agenda")
	void replacesAgendaPlaceholder() {
		String text = replace("[enlaceAgendar]", "https://kamerinos.test/agendar");

		assertThat(text).isEqualTo("https://kamerinos.test/agendar");
	}

	@Test
	@DisplayName("sustituye [enlaceTienda] por la URL real de la tienda")
	void replacesShopPlaceholder() {
		String text = replace("[enlaceTienda]", "https://kamerinos.test/shop");

		assertThat(text).isEqualTo("https://kamerinos.test/shop");
	}

	@Test
	@DisplayName("tambien cubre los enlaces de MotionParts")
	void replacesMotionPartsPlaceholders() {
		SuggestedLinkCollector collector = collector(
				"https://motionparts.test/products/abc", "https://motionparts.test/cart",
				"https://motionparts.test/checkout");

		String text = ChatController.replaceLinkPlaceholders(
				"[enlaceProducto] [enlaceCarrito] [enlaceCheckout]", collector.links());

		assertThat(text).isEqualTo("https://motionparts.test/products/abc https://motionparts.test/cart "
				+ "https://motionparts.test/checkout");
	}

	@Test
	@DisplayName("sin enlace recogido no inventa nada y deja el texto como esta")
	void leavesTextWhenNoLinkWasCollected() {
		assertThat(ChatController.replaceLinkPlaceholders("[enlaceAgendar]", List.of()))
				.isEqualTo("[enlaceAgendar]");
	}

	private static String replace(String placeholder, String url) {
		return ChatController.replaceLinkPlaceholders(placeholder, collector(url).links());
	}

	private static SuggestedLinkCollector collector(String... urls) {
		SuggestedLinkCollector collector = new SuggestedLinkCollector();
		for (String url : urls) {
			collector.add("Enlace", url);
		}
		return collector;
	}

}
