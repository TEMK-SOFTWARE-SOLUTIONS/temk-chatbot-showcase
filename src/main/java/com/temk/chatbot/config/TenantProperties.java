package com.temk.chatbot.config;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.Currency;
import java.util.Locale;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Perfil de negocio con el que este despliegue atiende a sus clientas.
 *
 * <p>El modelo de tenancy es <strong>un despliegue por negocio</strong> (ADR 0022): este servicio no
 * enruta entre tenants en runtime. Todo lo que identifica al negocio es configuracion del despliegue y
 * se inyecta por variables de entorno; el codigo no contiene nombres, ciudades ni verticales.
 *
 * @param defaultTenant id del tenant ({@code IA_TENANT_DEFAULT})
 * @param displayName nombre visible del negocio para los prompts ({@code IA_TENANT_DISPLAY_NAME})
 * @param timeZone zona horaria del negocio, en formato {@link ZoneId} ({@code IA_TENANT_TIMEZONE})
 * @param vertical sector o vertical del negocio ({@code IA_TENANT_VERTICAL}), por ejemplo estetica o automotriz
 * @param description descripcion corta del negocio para el prompt ({@code IA_TENANT_DESCRIPTION})
 * @param city ciudad de la sede ({@code IA_TENANT_CITY})
 * @param locale locale para formatos de fecha y moneda ({@code IA_TENANT_LOCALE})
 * @param currency codigo ISO 4217 de la moneda ({@code IA_TENANT_CURRENCY})
 * @param languageName nombre del idioma que usa el agente en el prompt ({@code IA_TENANT_LANGUAGE_NAME})
 * @param agentName nombre visible del asistente ({@code IA_TENANT_AGENT_NAME}); por ejemplo Toby en MotionParts
 */
@ConfigurationProperties("chatbot.tenant")
public record TenantProperties(
		@DefaultValue("kamerinos") String defaultTenant,
		@DefaultValue("Kamerinos SPA Bogota") String displayName,
		@DefaultValue("America/Bogota") String timeZone,
		@DefaultValue("estetica") String vertical,
		@DefaultValue("centro de estetica y bienestar") String description,
		@DefaultValue("Bogota") String city,
		@DefaultValue("es-CO") String locale,
		@DefaultValue("COP") String currency,
		@DefaultValue("espanol de Colombia") String languageName,
		@DefaultValue("Asistente") String agentName) {

	/**
	 * Valida la configuracion <strong>al arrancar</strong> (J-06 y ADR 0016): un tenant vacio, una zona
	 * horaria que no sea un {@link ZoneId} valido, un locale o una moneda invalidos fallan aqui con un
	 * mensaje claro, en vez de reventar con un 500 en el primer turno.
	 */
	public TenantProperties {
		requireText(defaultTenant, "chatbot.tenant.default-tenant (IA_TENANT_DEFAULT)");
		requireText(displayName, "chatbot.tenant.display-name (IA_TENANT_DISPLAY_NAME)");
		requireText(vertical, "chatbot.tenant.vertical (IA_TENANT_VERTICAL)");
		requireText(description, "chatbot.tenant.description (IA_TENANT_DESCRIPTION)");
		requireText(city, "chatbot.tenant.city (IA_TENANT_CITY)");
		requireText(languageName, "chatbot.tenant.language-name (IA_TENANT_LANGUAGE_NAME)");
		requireText(agentName, "chatbot.tenant.agent-name (IA_TENANT_AGENT_NAME)");
		try {
			ZoneId.of(timeZone == null ? "" : timeZone);
		}
		catch (DateTimeException ex) {
			// Sin encadenar la causa a proposito: el analizador de fallos de Spring muestra la causa RAIZ, y
			// con la DateTimeException encadenada el mensaje que ve el operador no nombraba la variable de
			// entorno (comprobado arrancando con 'America/Bogotá'). El valor invalido va en el mensaje.
			throw new IllegalArgumentException("chatbot.tenant.timezone (IA_TENANT_TIMEZONE) no es una zona horaria "
					+ "valida: " + timeZone);
		}
		if (locale == null || !locale.equals(Locale.forLanguageTag(locale).toLanguageTag())) {
			throw new IllegalArgumentException(
					"chatbot.tenant.locale (IA_TENANT_LOCALE) no es un locale valido: " + locale);
		}
		try {
			Currency.getInstance(currency == null ? "" : currency);
		}
		catch (IllegalArgumentException | NullPointerException ex) {
			throw new IllegalArgumentException(
					"chatbot.tenant.currency (IA_TENANT_CURRENCY) no es un codigo ISO 4217 valido: " + currency);
		}
	}

	/** @return la zona horaria del negocio como {@link ZoneId} */
	public ZoneId zoneId() {
		return ZoneId.of(this.timeZone);
	}

	/** @return el locale del negocio para formatear fechas y moneda */
	public Locale localeId() {
		return Locale.forLanguageTag(this.locale);
	}

	private static void requireText(String value, String property) {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException(property + " no puede estar vacio: el agente no tendria identidad");
		}
	}

}
