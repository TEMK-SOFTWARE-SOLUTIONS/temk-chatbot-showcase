package com.temk.chatbot.tenant;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.info.Info;
import org.springframework.core.io.ClassPathResource;

import com.temk.chatbot.agent.handoff.HandoffProperties;
import com.temk.chatbot.config.AgentProperties;
import com.temk.chatbot.config.TenantProperties;

/**
 * {@code /actuator/info} publica el perfil de herramientas y el perfil de handoff del despliegue: es
 * el punto para comprobar que un despliegue arranco con la configuracion que se esperaba (ADR 0022 y
 * ADR 0027).
 */
class TenantInfoContributorTest {

	@Test
	@DisplayName("publica toolsProfile CUSTOMER y handoff BEAUTY en el perfil por defecto")
	void publishesTheBeautyProfile() {
		Map<String, Object> chatbot = contribute(AgentProperties.ToolsProfile.CUSTOMER,
				HandoffProperties.defaults(), "customer-agent.v3.md");

		assertThat(agent(chatbot)).containsEntry("toolsProfile", "CUSTOMER")
				.containsEntry("prompt", "customer-agent.v3.md");
		assertThat(handoff(chatbot)).containsEntry("profile", "BEAUTY");
	}

	@Test
	@DisplayName("publica toolsProfile MOTIONPARTS y handoff AUTOMOTIVE en el perfil de MotionParts")
	void publishesTheMotionPartsProfile() {
		HandoffProperties automotive = new HandoffProperties(HandoffProperties.Profile.AUTOMOTIVE, List.of(),
				List.of(), List.of());
		Map<String, Object> chatbot = contribute(AgentProperties.ToolsProfile.MOTIONPARTS, automotive,
				"motionparts.v1.md");

		assertThat(agent(chatbot)).containsEntry("toolsProfile", "MOTIONPARTS")
				.containsEntry("prompt", "motionparts.v1.md");
		assertThat(handoff(chatbot)).containsEntry("profile", "AUTOMOTIVE");
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> contribute(AgentProperties.ToolsProfile toolsProfile,
			HandoffProperties handoffProperties, String promptFile) {
		TenantProperties tenant = new TenantProperties("motionparts", "MotionParts", "America/Bogota", "automotriz",
				"repuestos y accesorios para vehiculos", "Bogota", "es-CO", "COP", "espanol de Colombia", "Toby");
		AgentProperties agent = new AgentProperties(10, new ClassPathResource("prompts/" + promptFile), toolsProfile);
		Info.Builder builder = new Info.Builder();
		new TenantInfoContributor(tenant, agent, handoffProperties, "deepseek-flash").contribute(builder);
		return (Map<String, Object>) builder.build().getDetails().get("chatbot");
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> agent(Map<String, Object> chatbot) {
		return (Map<String, Object>) chatbot.get("agent");
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> handoff(Map<String, Object> chatbot) {
		return (Map<String, Object>) chatbot.get("handoff");
	}

}
