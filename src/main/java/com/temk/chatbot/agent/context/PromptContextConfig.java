package com.temk.chatbot.agent.context;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.temk.chatbot.backend.BackendClient;

/**
 * Registra el proveedor de contexto que corresponde al perfil de herramientas del despliegue.
 *
 * <ul>
 *   <li>{@code customer} (Kamerinos): identidad, consentimiento y resumen de la ficha estetica;
 *   <li>{@code motionparts} (Toby): garaje y vehiculo activo;
 *   <li>cualquier otro perfil: {@link NoopPromptContextProvider}.
 * </ul>
 *
 * <p>Los dos proveedores implementan el mismo {@link PromptContextProvider}, pero cada despliegue
 * registra exactamente uno para que el agente no consulte endpoints que su backend no expone.
 */
@Configuration(proxyBeanMethods = false)
public class PromptContextConfig {

	@Bean
	@ConditionalOnProperty(name = "chatbot.agent.tools-profile", havingValue = "customer")
	public PromptContextProvider customerPromptContextProvider(BackendClient backendClient) {
		return new CustomerPromptContextProvider(backendClient);
	}

	@Bean
	@ConditionalOnProperty(name = "chatbot.agent.tools-profile", havingValue = "motionparts")
	public PromptContextProvider motionPartsPromptContextProvider(BackendClient backendClient) {
		return new MotionPartsPromptContextProvider(backendClient);
	}

}
