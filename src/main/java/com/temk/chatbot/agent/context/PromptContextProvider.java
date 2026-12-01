package com.temk.chatbot.agent.context;

import java.util.Map;

import com.temk.chatbot.security.TurnToken;

/**
 * Fuente de contexto adicional para el prompt del agente (ADR 0025).
 *
 * <p>El backend es el dueno de la identidad y del contexto; este servicio solo pide un resumen
 * minimizado con el turn token. La implementacion por defecto no hace nada (Kamerinos). MotionParts
 * pide el garaje a {@code GET /me/context} e inyecta el vehiculo activo.
 */
public interface PromptContextProvider {

	/**
	 * @param turnToken identidad del turno ya verificada
	 * @return variables adicionales para el prompt; nunca {@code null}
	 */
	Map<String, Object> context(TurnToken turnToken);

}
