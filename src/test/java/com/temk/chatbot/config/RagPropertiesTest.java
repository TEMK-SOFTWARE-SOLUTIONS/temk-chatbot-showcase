package com.temk.chatbot.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/**
 * Binding y validacion de la configuracion de RAG (ADR 0024). RAG apagado por defecto; si se activa,
 * el proveedor seleccionado debe tener su configuracion completa.
 */
class RagPropertiesTest {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
			.withUserConfiguration(TestConfig.class);

	@Test
	@DisplayName("por defecto RAG esta apagado y el proveedor es cloud")
	void defaultsToDisabledCloud() {
		this.runner.run(context -> {
			assertThat(context).hasNotFailed();
			RagProperties properties = context.getBean(RagProperties.class);
			assertThat(properties.enabled()).isFalse();
			assertThat(properties.provider()).isEqualTo(RagProperties.Provider.CLOUD);
			assertThat(properties.model()).isEqualTo("text-embedding-3-small");
			assertThat(properties.dimensions()).isEqualTo(1536);
			assertThat(properties.topK()).isEqualTo(5);
			assertThat(properties.minSimilarity()).isEqualTo(0.75);
			assertThat(properties.chunkSize()).isEqualTo(600);
			assertThat(properties.chunkOverlap()).isEqualTo(100);
			assertThat(properties.maxChunksPerDocument()).isEqualTo(500);
			assertThat(properties.ingestPath()).isEmpty();
		});
	}

	@Test
	@DisplayName("cloud activo sin clave falla al arrancar")
	void rejectsCloudWithoutKey() {
		this.runner.withPropertyValues("chatbot.rag.enabled=true", "chatbot.rag.provider=CLOUD",
				"chatbot.rag.cloud-api-key=").run(context -> {
					assertThat(context).hasFailed();
					assertThat(context.getStartupFailure()).hasStackTraceContaining("IA_RAG_CLOUD_API_KEY");
				});
	}

	@Test
	@DisplayName("local activo sin URL falla al arrancar")
	void rejectsLocalWithoutBaseUrl() {
		this.runner.withPropertyValues("chatbot.rag.enabled=true", "chatbot.rag.provider=LOCAL",
				"chatbot.rag.local-base-url=").run(context -> {
					assertThat(context).hasFailed();
					assertThat(context.getStartupFailure()).hasStackTraceContaining("IA_RAG_LOCAL_BASE_URL");
				});
	}

	@Test
	@DisplayName("RAG apagado no exige clave ni URL")
	void doesNotValidateWhenDisabled() {
		this.runner.withPropertyValues("chatbot.rag.enabled=false", "chatbot.rag.cloud-api-key=",
				"chatbot.rag.local-base-url=").run(context -> assertThat(context).hasNotFailed());
	}

	@Test
	@DisplayName("provider local usa el modelo y la dimension locales")
	void localUsesLocalModelAndDimensions() {
		this.runner.withPropertyValues("chatbot.rag.provider=LOCAL", "chatbot.rag.local-model=nomic-embed-text",
				"chatbot.rag.local-dimensions=768").run(context -> {
					RagProperties properties = context.getBean(RagProperties.class);
					assertThat(properties.provider()).isEqualTo(RagProperties.Provider.LOCAL);
					assertThat(properties.model()).isEqualTo("nomic-embed-text");
					assertThat(properties.dimensions()).isEqualTo(768);
				});
	}

	@Test
	@DisplayName("el solape debe ser menor que el fragmento")
	void rejectsOverlapNotSmallerThanChunk() {
		this.runner.withPropertyValues("chatbot.rag.enabled=true", "chatbot.rag.cloud-api-key=test",
				"chatbot.rag.chunk-size=10", "chatbot.rag.chunk-overlap=10").run(context -> {
					assertThat(context).hasFailed();
					assertThat(context.getStartupFailure()).hasStackTraceContaining("IA_RAG_CHUNK_OVERLAP");
				});
	}

	@Test
	@DisplayName("una dimension mayor que la columna vector(1536) falla cerrado")
	void rejectsDimensionsAboveTheColumn() {
		this.runner.withPropertyValues("chatbot.rag.enabled=true", "chatbot.rag.provider=LOCAL",
				"chatbot.rag.local-dimensions=2048").run(context -> {
					assertThat(context).hasFailed();
					assertThat(context.getStartupFailure()).hasStackTraceContaining("1536");
				});
	}

	@Test
	@DisplayName("top-k debe ser positivo")
	void rejectsNonPositiveTopK() {
		this.runner.withPropertyValues("chatbot.rag.enabled=true", "chatbot.rag.cloud-api-key=test",
				"chatbot.rag.top-k=0").run(context -> {
					assertThat(context).hasFailed();
					assertThat(context.getStartupFailure()).hasStackTraceContaining("IA_RAG_TOP_K");
				});
	}

	@Configuration(proxyBeanMethods = false)
	@EnableConfigurationProperties(RagProperties.class)
	static class TestConfig {
	}

}
