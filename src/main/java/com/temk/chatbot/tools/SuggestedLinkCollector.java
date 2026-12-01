package com.temk.chatbot.tools;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.springframework.util.StringUtils;

/**
 * Recoge los enlaces que devuelven las herramientas de enlace durante un turno para exponerlos en
 * {@code reply.links}.
 *
 * <p>Igual que el colector de fuentes del RAG, se crea una instancia por turno y viaja al modelo en el
 * {@code ToolContext}; las herramientas la rellenan desde el hilo en que se ejecuten. Es
 * {@link CopyOnWriteArrayList} porque el tool calling puede correr en otro hilo y el controlador la lee
 * al terminar.
 *
 * <p>Los enlaces son una <strong>decision del codigo</strong>, nunca del modelo: la etiqueta la fija la
 * herramienta y la URL sale de la configuracion del tenant (R12). Se deduplica por URL y se acota el
 * numero de enlaces para que la respuesta no crezca sin control.
 */
public final class SuggestedLinkCollector {

	/** Clave del {@code ToolContext} con la instancia del colector. */
	public static final String TOOL_CONTEXT_KEY = "suggestedLinkCollector";

	/** Numero maximo de enlaces devueltos en un turno. */
	public static final int MAX_LINKS = 5;

	private final List<SuggestedLink> links = new CopyOnWriteArrayList<>();

	/**
	 * Anade un enlace si la URL es util y no estaba ya en el turno.
	 *
	 * @param label texto del enlace decidido por el codigo
	 * @param url destino publico; {@code null}, vacio o en blanco se ignora
	 */
	public void add(String label, String url) {
		if (!StringUtils.hasText(label) || !StringUtils.hasText(url) || this.links.size() >= MAX_LINKS) {
			return;
		}
		String normalized = url.trim();
		if (this.links.stream().noneMatch(existing -> existing.url().equals(normalized))) {
			this.links.add(new SuggestedLink(label.trim(), normalized));
		}
	}

	/** @return copia inmutable de los enlaces recogidos, en orden de aparicion */
	public List<SuggestedLink> links() {
		return List.copyOf(this.links);
	}

	/**
	 * Enlace sugerido por una herramienta.
	 *
	 * @param label texto para la persona (por ejemplo "Ver producto")
	 * @param url destino publico
	 */
	public record SuggestedLink(String label, String url) {
	}

}
