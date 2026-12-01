package com.temk.chatbot.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.temk.chatbot.api.dto.ChatResponseDto;
import com.temk.chatbot.knowledge.KnowledgeRetrievalService.KnowledgeSource;

/** Mapping de las fuentes del RAG al contrato de respuesta. */
class ChatControllerSourcesTest {

	@Test
	@DisplayName("mapea titulo y referencia del documento")
	void mapsSources() {
		List<ChatResponseDto.Source> sources = ChatController.toSources(List.of(
				new KnowledgeSource("chunk-1", "Politicas", "politicas.md", "Devoluciones en 30 dias", 0.9)));

		assertThat(sources).singleElement().satisfies(source -> {
			assertThat(source.title()).isEqualTo("Politicas");
			assertThat(source.ref()).isEqualTo("politicas.md");
		});
	}

	@Test
	@DisplayName("sin fuentes devuelve una lista vacia inmutable")
	void handlesNoSources() {
		assertThat(ChatController.toSources(List.of())).isEmpty();
		assertThat(ChatController.toSources(null)).isEmpty();
	}

}
