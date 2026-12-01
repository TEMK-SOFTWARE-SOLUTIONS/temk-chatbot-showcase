package com.temk.chatbot.tenant;

import java.util.Map;

import org.springframework.boot.actuate.info.Info;
import org.springframework.boot.actuate.info.InfoContributor;

import com.temk.chatbot.agent.handoff.HandoffProperties;
import com.temk.chatbot.config.AgentProperties;
import com.temk.chatbot.config.TenantProperties;

/**
 * Publica en {@code /actuator/info} el contexto con el que este servicio atiende los turnos (J-06 y
 * ADR 0016): tenant, zona horaria, prompt, perfil de herramientas, perfil de handoff y modelo.
 *
 * <p>Es el punto de comparacion para el otro lado y para operacion: los dos valores que pueden desalinearse
 * en el despliegue (tenant y zona horaria) quedan consultables sin abrir la base ni los logs, y de paso
 * {@code /actuator/info} deja de estar vacio (hallazgo A-13). El endpoint vive en la red interna
 * ({@code ia-bot} no publica puertos) y no revela ningun secreto: tenant, zona, version del prompt y nombre
 * del modelo son configuracion.
 *
 * <p><strong>Limite:</strong> esto publica lo que cree este servicio, no lo que tiene el backend; la
 * comprobacion efectiva la hace {@link TenantCouplingCheck} con la zona que llega en cada turno.
 */
public class TenantInfoContributor implements InfoContributor {

	private final TenantProperties tenantProperties;

	private final AgentProperties agentProperties;

	private final HandoffProperties handoffProperties;

	private final String model;

	public TenantInfoContributor(TenantProperties tenantProperties, AgentProperties agentProperties,
			HandoffProperties handoffProperties, String model) {
		this.tenantProperties = tenantProperties;
		this.agentProperties = agentProperties;
		this.handoffProperties = handoffProperties;
		this.model = model;
	}

	@Override
	public void contribute(Info.Builder builder) {
		builder.withDetail("chatbot", Map.of(
				"tenant",
				Map.of("id", this.tenantProperties.defaultTenant(), "timezone", this.tenantProperties.timeZone(),
						"vertical", this.tenantProperties.vertical(), "locale", this.tenantProperties.locale(),
						"currency", this.tenantProperties.currency(), "agentName", this.tenantProperties.agentName()),
				"agent", Map.of("prompt", promptName(), "toolsProfile", this.agentProperties.toolsProfile().name()),
				"handoff", Map.of("profile", this.handoffProperties.profile().name()),
				"llm", Map.of("model", this.model)));
	}

	private String promptName() {
		String filename = this.agentProperties.customerPrompt() == null ? null
				: this.agentProperties.customerPrompt().getFilename();
		return filename == null ? "unknown" : filename;
	}

}
