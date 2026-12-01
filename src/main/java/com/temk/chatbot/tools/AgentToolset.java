package com.temk.chatbot.tools;

/**
 * Conjunto de herramientas que se registra en el {@code ChatClient} del agente CLIENTAS.
 *
 * <p>Permite que el mismo agente atienda verticales distintos (ADR 0022) sin forks: el perfil del
 * despliegue ({@code chatbot.agent.tools-profile}) selecciona las herramientas de catalogo/agenda o
 * las de repuestos/garaje. El objeto devuelto es un POJO con metodos {@code @Tool}; Spring AI lo
 * envuelve con {@code ToolCallbacks.from(...)}.
 */
public interface AgentToolset {

	/** @return el POJO con las herramientas anotadas con {@code @Tool} */
	Object tools();

}
