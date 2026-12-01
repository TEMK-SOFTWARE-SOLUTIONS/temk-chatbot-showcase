package com.temk.chatbot.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.ZoneId;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Validacion de la configuracion de tenant <strong>al arrancar</strong> (J-06 y ADR 0016): con una errata en
 * la zona horaria el servicio antes arrancaba y fallaba con un 500 en el primer turno.
 */
class TenantPropertiesTest {

	@Test
	@DisplayName("acepta una zona horaria valida")
	void acceptsAValidZone() {
		assertThat(new TenantProperties("kamerinos", "Kamerinos SPA Bogota", "America/Bogota", "estetica",
				"centro de estetica y bienestar", "Bogota", "es-CO", "COP", "espanol de Colombia", "Asistente").zoneId())
				.isEqualTo(ZoneId.of("America/Bogota"));
	}

	@Test
	@DisplayName("una zona horaria con errata falla al construir la configuracion")
	void rejectsAnInvalidZone() {
		assertThatThrownBy(() -> new TenantProperties("kamerinos", "Kamerinos SPA Bogota", "America/Bogotá", "estetica",
				"centro de estetica y bienestar", "Bogota", "es-CO", "COP", "espanol de Colombia", "Asistente"))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("IA_TENANT_TIMEZONE");
	}

	@Test
	@DisplayName("un tenant vacio falla al construir la configuracion")
	void rejectsABlankTenant() {
		assertThatThrownBy(() -> new TenantProperties(" ", "Kamerinos SPA Bogota", "America/Bogota", "estetica",
				"centro de estetica y bienestar", "Bogota", "es-CO", "COP", "espanol de Colombia", "Asistente"))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("IA_TENANT_DEFAULT");
	}

	@Test
	@DisplayName("un locale invalido falla al arrancar")
	void rejectsAnInvalidLocale() {
		assertThatThrownBy(() -> new TenantProperties("kamerinos", "Kamerinos SPA Bogota", "America/Bogota",
				"estetica", "centro de estetica y bienestar", "Bogota", "es_CO", "COP", "espanol de Colombia", "Asistente"))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("IA_TENANT_LOCALE");
	}

	@Test
	@DisplayName("un nombre de agente vacio falla al arrancar")
	void rejectsABlankAgentName() {
		assertThatThrownBy(() -> new TenantProperties("kamerinos", "Kamerinos SPA Bogota", "America/Bogota",
				"estetica", "centro de estetica y bienestar", "Bogota", "es-CO", "COP", "espanol de Colombia", " "))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("IA_TENANT_AGENT_NAME");
	}

	@Test
	@DisplayName("una moneda que no es ISO 4217 falla al arrancar")
	void rejectsAnInvalidCurrency() {
		assertThatThrownBy(() -> new TenantProperties("kamerinos", "Kamerinos SPA Bogota", "America/Bogota",
				"estetica", "centro de estetica y bienestar", "Bogota", "es-CO", "PESO", "espanol de Colombia", "Asistente"))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("IA_TENANT_CURRENCY");
	}

}
