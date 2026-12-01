package com.temk.chatbot.agent.customer;

import org.springframework.ai.chat.prompt.PromptTemplate;

/**
 * Prompt de sistema de un agente CLIENTAS junto con su version.
 *
 * <p>La version se deriva del nombre del fichero ({@code customer-agent.v5.md} → {@code customer-agent.v5}),
 * de modo que un perfil de negocio pueda traer su propio prompt sin tocar codigo ni duplicar la version en
 * una constante. La version se registra en cada turno ({@code ia.turn_log}).
 *
 * @param template plantilla con los marcadores del perfil de negocio
 * @param version version legible del prompt, registrada en cada turno
 */
public record CustomerPrompt(PromptTemplate template, String version) {
}
