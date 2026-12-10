package pe.edu.unmsm.fisi.retail.integracion.eventos;

import org.springframework.amqp.AmqpRejectAndDontRequeueException;

/** Mensaje ilegible o incompleto: va directo a la DLQ, sin reintentos ({@code eventos-asincronos.md} §4.1). */
public class EventoInvalidoException extends AmqpRejectAndDontRequeueException {

    public EventoInvalidoException(String mensaje) {
        super(mensaje);
    }
}
