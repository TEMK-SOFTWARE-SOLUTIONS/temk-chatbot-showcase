package com.temk.chatbot.agent.customer;

import com.temk.chatbot.security.TurnToken;

/**
 * Formato de respuesta que el prompt pide al modelo segun el canal del turno (B6, Fase 4).
 *
 * <p>El agente es el mismo, pero el canal no interpreta lo mismo: WhatsApp muestra texto plano y no
 * entiende Markdown (A-24), mientras que el chat web si. La instruccion se inyecta en el prompt como
 * variable, de modo que un cambio de formato no obliga a duplicar el prompt por canal.
 */
public final class ChannelResponseFormat {

	/** Nombre de la variable del prompt con el nombre del canal. */
	public static final String CHANNEL_PARAM = "canal";

	/** Nombre de la variable del prompt con las instrucciones de formato. */
	public static final String FORMAT_PARAM = "formatoRespuesta";

	private ChannelResponseFormat() {
	}

	/**
	 * @param channel canal del turno (nunca {@code null})
	 * @return instrucciones de formato para ese canal
	 */
	public static String instructions(TurnToken.Channel channel) {
		return channel == TurnToken.Channel.WHATSAPP ? whatsapp() : web();
	}

	private static String whatsapp() {
		return """
				Estas respondiendo por WhatsApp, que NO interpreta Markdown. Escribe texto plano:
				- No uses **negrita**, encabezados con #, tablas, bloques de codigo ni listas anidadas.
				- Si necesitas destacar algo, usa *asteriscos simples*, el unico enfasis que WhatsApp muestra.
				- Los enlaces van como URL completa dentro del texto; no uses la sintaxis [texto](url).
				- Se breve: una a tres frases y un solo tema por mensaje. Separa ideas con saltos de linea.
				""";
	}

	private static String web() {
		return """
				Estas respondiendo en el chat web, que si interpreta Markdown: puedes usar **negrita**, listas
				y enlaces con moderacion. Se breve: dos a cuatro frases.
				""";
	}

}
