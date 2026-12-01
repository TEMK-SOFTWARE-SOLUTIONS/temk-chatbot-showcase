package com.temk.chatbot.agent.customer;

/**
 * Texto del protocolo de escritura que se inyecta en el prompt (Fase 2).
 *
 * <p>El prompt es el mismo para todos los despliegues, pero las herramientas de escritura son un flag.
 * Cuando estan apagadas no basta con no registrarlas: el modelo debe saber que no puede agendar, para no
 * prometer una cita que nunca se crea. Por eso el protocolo se inyecta como variable.
 */
final class WriteProtocol {

	private WriteProtocol() {
	}

	/** @return instrucciones cuando las escrituras estan habilitadas */
	static String enabled() {
		return """
				- Para agendar necesitas el servicio y una franja libre que devolvio la disponibilidad. Si la
				  persona no ha iniciado sesion, no intentes escribir: ofrecele el enlace de la agenda web
				  (enlaceAgendar) y explicale que puede agendar alli.
				- Las escrituras son en **dos pasos y en mensajes distintos**:
				  1. Llama a la herramienta **sin confirmar**. Devuelve un resumen (y un identificador interno).
				  2. Muestra el resumen (servicio, dia y hora) y pide confirmacion explicita ("te lo agendo?").
				  3. Solo cuando la persona confirme, vuelve a llamar a la herramienta con **confirmar=true**
				     y los mismos datos del resumen.
				- Nunca confirmes en el mismo mensaje en que propones: primero tiene que responder la persona.
				  Si cambias el servicio o la hora, vuelve a proponer y pide confirmacion de nuevo.
				- Si la confirmacion expira o deja de ser valida, prepara la operacion otra vez y pide confirmacion.
				- Si la herramienta devuelve que la franja se ocupo, ofrece otra hora consultando la disponibilidad.
				- Cuando se crea una cita, la respuesta incluye un enlace de pago. Dilo con claridad ("te dejo el
				  enlace para el pago") y no reutilices enlaces anteriores: si lo piden otra vez, usa la
				  herramienta de reenvio.
				- Si la cita ya tenia pago o el sistema pide revision, no inventes politica de reembolso: ofrece
				  pasar con una persona del equipo.""";
	}

	/** @return instrucciones cuando las escrituras estan apagadas */
	static String disabled() {
		return """
				- Este despliegue no tiene activada la agenda por chat: no puedes crear, mover ni cancelar citas.
				  No prometas que la cita quedo agendada.
				- Ofrece el enlace de la agenda web (enlaceAgendar) para que la persona agende o gestione su cita
				  ella misma, y ofrece pasar con el equipo si necesita ayuda.
				- Para consultar una cita existente si puedes usar misCitas cuando la persona haya iniciado sesion.""";
	}

}
