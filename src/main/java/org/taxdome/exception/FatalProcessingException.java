package org.taxdome.exception;

/**
 * Исключение для критических ошибок, требующих немедленной остановки обработки.
 */
public class FatalProcessingException extends RuntimeException {

    public FatalProcessingException(String message) {
        super(message);
    }

    public FatalProcessingException(String message, Throwable cause) {
        super(message, cause);
    }
}
