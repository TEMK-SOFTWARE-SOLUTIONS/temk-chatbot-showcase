package com.temk.chatbot.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.temk.chatbot.api.dto.ChatResponseDto;
import com.temk.chatbot.tools.SuggestedLinkCollector.SuggestedLink;

/** Mapping de los enlaces que devuelven las herramientas al contrato de respuesta. */
class ChatControllerLinksTest {

	@Test
	@DisplayName("mapea etiqueta y URL decididas por el codigo")
	void mapsLinks() {
		List<ChatResponseDto.Link> links = ChatController.toLinks(
				List.of(new SuggestedLink("Ver producto", "https://tienda.example/products/1")));

		assertThat(links).singleElement().satisfies(link -> {
			assertThat(link.label()).isEqualTo("Ver producto");
			assertThat(link.url()).isEqualTo("https://tienda.example/products/1");
		});
	}

	@Test
	@DisplayName("sin enlaces devuelve una lista vacia inmutable")
	void handlesNoLinks() {
		assertThat(ChatController.toLinks(List.of())).isEmpty();
		assertThat(ChatController.toLinks(null)).isEmpty();
	}

}
