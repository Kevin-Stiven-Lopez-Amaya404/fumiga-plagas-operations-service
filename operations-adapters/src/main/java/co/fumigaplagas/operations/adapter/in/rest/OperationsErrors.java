package co.fumigaplagas.operations.adapter.in.rest;

import co.fumigaplagas.operations.domain.OperationsException;
import co.fumigaplagas.platform.web.ErrorEnvelope;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Traduce las reglas de negocio de operations a HTTP (404, 409, 422) para todos sus controladores. */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(basePackages = "co.fumigaplagas.operations")
public class OperationsErrors {

    @ExceptionHandler(OperationsException.class)
    ResponseEntity<ErrorEnvelope> domainError(OperationsException e) {
        HttpStatus status = switch (e.kind()) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            case INVALID -> HttpStatus.UNPROCESSABLE_ENTITY;
        };
        return ResponseEntity.status(status).body(ErrorEnvelope.of(e.code(), e.getMessage()));
    }
}
