package com.temk.chatbot.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.StringUtils;

/**
 * Configuracion de RAG y del proveedor de embeddings.
 *
 * <p>Decision (ADR 0024): el proveedor por defecto es <strong>cloud</strong>
 * ({@code text-embedding-3-small}) y cada despliegue puede cambiarlo a <strong>local</strong>
 * (Ollama) sin tocar codigo. RAG sigue apagado por defecto ({@code enabled=false}) aunque el MVP ya
 * este implementado: activarlo es una decision del despliegue.
 *
 * @param enabled si el RAG esta activo; apagado por defecto
 * @param provider proveedor de embeddings: {@code CLOUD} o {@code LOCAL}
 * @param cloudBaseUrl URL base del proveedor cloud (sin {@code /v1})
 * @param cloudApiKey clave del proveedor cloud; obligatoria si {@code enabled} y {@code provider=CLOUD}
 * @param cloudModel modelo cloud
 * @param cloudDimensions dimension del vector cloud
 * @param localBaseUrl URL base de Ollama (u otro servidor compatible con {@code /api/embed})
 * @param localModel modelo local
 * @param localDimensions dimension del vector local
 * @param connectTimeout timeout de conexion del cliente HTTP de embeddings
 * @param readTimeout timeout de lectura del cliente HTTP de embeddings
 * @param topK numero maximo de fragmentos que se devuelven al agente
 * @param minSimilarity umbral minimo de similitud de coseno (0..1); por debajo se responde "no se"
 * @param chunkSize tamano del fragmento en palabras (aproximacion de tokens)
 * @param chunkOverlap solape entre fragmentos en palabras
 * @param maxChunksPerDocument tope de fragmentos por documento (protege de subir un PDF enorme)
 * @param ingestPath ruta local de documentos a ingerir al arrancar; vacia = no se ingiere nada
 */
@ConfigurationProperties("chatbot.rag")
public record RagProperties(
		@DefaultValue("false") boolean enabled,
		@DefaultValue("CLOUD") Provider provider,
		@DefaultValue("https://api.openai.com") String cloudBaseUrl,
		@DefaultValue("") String cloudApiKey,
		@DefaultValue("text-embedding-3-small") String cloudModel,
		@DefaultValue("1536") int cloudDimensions,
		@DefaultValue("http://localhost:11434") String localBaseUrl,
		@DefaultValue("nomic-embed-text") String localModel,
		@DefaultValue("768") int localDimensions,
		@DefaultValue("3s") Duration connectTimeout,
		@DefaultValue("20s") Duration readTimeout,
		@DefaultValue("5") int topK,
		@DefaultValue("0.75") double minSimilarity,
		@DefaultValue("600") int chunkSize,
		@DefaultValue("100") int chunkOverlap,
		@DefaultValue("500") int maxChunksPerDocument,
		@DefaultValue("") String ingestPath) {

	/** Dimension fija de la columna vectorial (ADR 0028); los vectores mas cortos se rellenan con ceros. */
	public static final int MAX_VECTOR_DIMENSIONS = 1536;

	/** Proveedor de embeddings soportado. */
	public enum Provider {

		/** Proveedor cloud compatible con la API de embeddings de OpenAI. */
		CLOUD,

		/** Servidor local compatible con Ollama ({@code /api/embed}). */
		LOCAL

	}

	/**
	 * Valida la configuracion al arrancar solo cuando RAG esta activo: un proveedor cloud sin clave o
	 * un proveedor local sin URL fallan cerrado en vez de reventar en el primer turno.
	 */
	public RagProperties {
		if (enabled) {
			if (provider == null) {
				throw new IllegalArgumentException("chatbot.rag.provider (IA_RAG_PROVIDER) no puede estar vacio");
			}
			switch (provider) {
				case CLOUD -> {
					requireText(cloudBaseUrl, "chatbot.rag.cloud-base-url (IA_RAG_CLOUD_BASE_URL)");
					requireText(cloudApiKey, "chatbot.rag.cloud-api-key (IA_RAG_CLOUD_API_KEY)");
					requireText(cloudModel, "chatbot.rag.cloud-model (IA_RAG_CLOUD_MODEL)");
					requirePositive(cloudDimensions, "chatbot.rag.cloud-dimensions (IA_RAG_CLOUD_DIMENSIONS)");
				}
				case LOCAL -> {
					requireText(localBaseUrl, "chatbot.rag.local-base-url (IA_RAG_LOCAL_BASE_URL)");
					requireText(localModel, "chatbot.rag.local-model (IA_RAG_LOCAL_MODEL)");
					requirePositive(localDimensions, "chatbot.rag.local-dimensions (IA_RAG_LOCAL_DIMENSIONS)");
				}
			}
			// En el constructor compacto los campos aun no estan asignados: se calcula desde los parametros.
			int effectiveDimensions = provider == Provider.LOCAL ? localDimensions : cloudDimensions;
			if (effectiveDimensions > MAX_VECTOR_DIMENSIONS) {
				throw new IllegalArgumentException("La dimension del proveedor de embeddings (" + effectiveDimensions
						+ ") supera la columna vector(" + MAX_VECTOR_DIMENSIONS + ") de ADR 0028");
			}
			requirePositive(topK, "chatbot.rag.top-k (IA_RAG_TOP_K)");
			if (minSimilarity < 0 || minSimilarity > 1) {
				throw new IllegalArgumentException("chatbot.rag.min-similarity (IA_RAG_MIN_SIMILARITY) debe estar entre 0 y 1");
			}
			requirePositive(chunkSize, "chatbot.rag.chunk-size (IA_RAG_CHUNK_SIZE)");
			if (chunkOverlap < 0 || chunkOverlap >= chunkSize) {
				throw new IllegalArgumentException(
						"chatbot.rag.chunk-overlap (IA_RAG_CHUNK_OVERLAP) debe ser >= 0 y menor que chunk-size");
			}
			requirePositive(maxChunksPerDocument,
					"chatbot.rag.max-chunks-per-document (IA_RAG_MAX_CHUNKS_PER_DOCUMENT)");
		}
	}

	/** @return el modelo del proveedor seleccionado */
	public String model() {
		return this.provider == Provider.LOCAL ? this.localModel : this.cloudModel;
	}

	/** @return la dimension del vector del proveedor seleccionado */
	public int dimensions() {
		return this.provider == Provider.LOCAL ? this.localDimensions : this.cloudDimensions;
	}

	private static void requireText(String value, String property) {
		if (!StringUtils.hasText(value)) {
			throw new IllegalArgumentException(property + " es obligatorio cuando chatbot.rag.enabled=true");
		}
	}

	private static void requirePositive(int value, String property) {
		if (value <= 0) {
			throw new IllegalArgumentException(property + " debe ser mayor que cero");
		}
	}

}
