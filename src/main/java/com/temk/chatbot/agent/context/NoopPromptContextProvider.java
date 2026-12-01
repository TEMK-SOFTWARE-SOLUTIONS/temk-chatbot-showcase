package com.temk.chatbot.agent.context;

import java.util.Map;

import com.temk.chatbot.security.TurnToken;

/**
 * Contexto neutro: no llama al backend y deja los huecos de contexto en sus valores por defecto.
 *
 * <p>Es el comportamiento de cualquier perfil de herramientas sin proveedor propio. Los valores por
 * defecto tambien permiten que un prompt que referencie el contexto (por ejemplo el de Kamerinos)
 * renderice aunque el perfil no haya activado su proveedor.
 */
public class NoopPromptContextProvider implements PromptContextProvider {

	@Override
	public Map<String, Object> context(TurnToken turnToken) {
		return Map.of("nombreCliente", "", "consentimientoDatosSensibles", "no otorgado", "contextoEstetico",
				"sin ficha estetica autorizada", "vehiculoActivo", "no registrado", "vehiculoActivoId", "",
				"garajeResumen", "sin vehiculos registrados");
	}

}
