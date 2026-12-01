package com.temk.chatbot.tools;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Colector de enlaces del turno: deduplicacion, validacion y tope. */
class SuggestedLinkCollectorTest {

	@Test
	@DisplayName("anade etiqueta y URL en orden de aparicion")
	void addsLinks() {
		SuggestedLinkCollector collector = new SuggestedLinkCollector();

		collector.add("Ver producto", "https://tienda.example/products/1");
		collector.add("Ir al carrito", "https://tienda.example/cart");

		assertThat(collector.links()).containsExactly(
				new SuggestedLinkCollector.SuggestedLink("Ver producto", "https://tienda.example/products/1"),
				new SuggestedLinkCollector.SuggestedLink("Ir al carrito", "https://tienda.example/cart"));
	}

	@Test
	@DisplayName("no duplica la misma URL aunque cambie la etiqueta")
	void deduplicatesByUrl() {
		SuggestedLinkCollector collector = new SuggestedLinkCollector();

		collector.add("Ver producto", "https://tienda.example/products/1");
		collector.add("Otro texto", "https://tienda.example/products/1");

		assertThat(collector.links()).singleElement()
				.satisfies(link -> assertThat(link.label()).isEqualTo("Ver producto"));
	}

	@Test
	@DisplayName("ignora etiquetas o URLs vacias y recorta espacios")
	void ignoresBlankValues() {
		SuggestedLinkCollector collector = new SuggestedLinkCollector();

		collector.add(null, "https://tienda.example/cart");
		collector.add("Ir al carrito", "  ");
		collector.add("Ir al carrito", " https://tienda.example/cart ");

		assertThat(collector.links()).containsExactly(
				new SuggestedLinkCollector.SuggestedLink("Ir al carrito", "https://tienda.example/cart"));
	}

	@Test
	@DisplayName("acota el numero de enlaces por turno")
	void capsTheList() {
		SuggestedLinkCollector collector = new SuggestedLinkCollector();

		for (int i = 0; i <= SuggestedLinkCollector.MAX_LINKS; i++) {
			collector.add("Enlace " + i, "https://tienda.example/" + i);
		}

		assertThat(collector.links()).hasSize(SuggestedLinkCollector.MAX_LINKS);
	}

}
