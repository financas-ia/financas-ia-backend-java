package com.example.financas.shared.exception;

import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.shared.exception.dto.FieldErrorDTO;
import com.example.financas.shared.exception.dto.RestErrorMessage;
import com.example.financas.shared.exception.dto.RestValidationErrorMessage;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.List;

@ControllerAdvice
public class RestExceptionHandle extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(RestExceptionHandle.class);

    static final String UNAUTHORIZED_MESSAGE = "Authentication required or invalid credentials";
    static final String FORBIDDEN_MESSAGE = "Access denied";
    static final String CONFLICT_MESSAGE = "Operation conflicts with existing data";
    static final String VALIDATION_MESSAGE = "Validation failed";
    static final String INTERNAL_MESSAGE = "Internal server error";
    static final String UNAVAILABLE_MESSAGE = "Assistente indisponível no momento";
    static final String PAYLOAD_TOO_LARGE_MESSAGE = "Uploaded file exceeds the maximum allowed size";

    @ExceptionHandler(NotFoundException.class)
    private ResponseEntity<RestErrorMessage> notFoundExceptionHandler(NotFoundException ex) {
        return error(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(ConflictException.class)
    private ResponseEntity<RestErrorMessage> conflictException(ConflictException ex) {
        return error(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(ForbiddenException.class)
    private ResponseEntity<RestErrorMessage> forbiddenException(ForbiddenException ex) {
        return error(HttpStatus.FORBIDDEN, ex.getMessage());
    }

    @ExceptionHandler(BadRequestException.class)
    private ResponseEntity<RestErrorMessage> badRequestException(BadRequestException ex) {
        return error(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(TooManyRequestsException.class)
    private ResponseEntity<RestErrorMessage> tooManyRequests(TooManyRequestsException ex) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds()))
                .body(new RestErrorMessage(HttpStatus.TOO_MANY_REQUESTS, ex.getMessage()));
    }

    // Mensagem fixa: nunca expoe a mensagem do provedor (Gemini).
    @ExceptionHandler(ServiceUnavailableException.class)
    private ResponseEntity<RestErrorMessage> serviceUnavailable(ServiceUnavailableException ex) {
        return error(HttpStatus.SERVICE_UNAVAILABLE, UNAVAILABLE_MESSAGE);
    }

    @ExceptionHandler(ExternalServiceException.class)
    private ResponseEntity<RestErrorMessage> externalServiceException(ExternalServiceException ex) {
        log.error("External service failure", ex);
        return error(HttpStatus.BAD_GATEWAY, ex.getMessage());
    }

    // Mensagem fixa: nao revela se foi e-mail inexistente, senha errada, codigo 2FA invalido etc.
    @ExceptionHandler(AuthenticationException.class)
    private ResponseEntity<RestErrorMessage> authenticationException(AuthenticationException ex) {
        return error(HttpStatus.UNAUTHORIZED, UNAUTHORIZED_MESSAGE);
    }

    @ExceptionHandler(AccessDeniedException.class)
    private ResponseEntity<RestErrorMessage> accessDeniedException(AccessDeniedException ex) {
        return error(HttpStatus.FORBIDDEN, FORBIDDEN_MESSAGE);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    private ResponseEntity<RestErrorMessage> dataIntegrityViolation(DataIntegrityViolationException ex) {
        log.warn("Data integrity violation", ex);
        return error(HttpStatus.CONFLICT, CONFLICT_MESSAGE);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    private ResponseEntity<RestValidationErrorMessage> constraintViolation(ConstraintViolationException ex) {
        List<FieldErrorDTO> errors = ex.getConstraintViolations().stream()
                .map(v -> new FieldErrorDTO(v.getPropertyPath().toString(), v.getMessage()))
                .toList();
        return validationError(errors);
    }

    // Handler generico: precisa conviver com os de AuthenticationException/AccessDeniedException acima.
    @ExceptionHandler(Exception.class)
    private ResponseEntity<RestErrorMessage> unexpectedException(Exception ex) {
        log.error("Unexpected error", ex);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, INTERNAL_MESSAGE);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<FieldErrorDTO> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(f -> new FieldErrorDTO(f.getField(), f.getDefaultMessage()))
                .toList();
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(
                new RestValidationErrorMessage(HttpStatus.BAD_REQUEST, VALIDATION_MESSAGE, errors));
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<FieldErrorDTO> errors = ex.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream()
                        .map(e -> new FieldErrorDTO(result.getMethodParameter().getParameterName(),
                                e.getDefaultMessage())))
                .toList();
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(
                new RestValidationErrorMessage(HttpStatus.BAD_REQUEST, VALIDATION_MESSAGE, errors));
    }

    @Override
    protected ResponseEntity<Object> handleMaxUploadSizeExceededException(MaxUploadSizeExceededException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(
                new RestErrorMessage(HttpStatus.PAYLOAD_TOO_LARGE, PAYLOAD_TOO_LARGE_MESSAGE));
    }

    // Excecoes padrao do Spring MVC (JSON invalido, parametro ausente, 405...) saem como RestErrorMessage.
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
            HttpStatusCode statusCode, WebRequest request) {
        HttpStatus status = HttpStatus.resolve(statusCode.value());
        if (status == null) {
            status = HttpStatus.INTERNAL_SERVER_ERROR;
        }
        String message;
        if (status.is5xxServerError()) {
            log.error("Unexpected error", ex);
            message = INTERNAL_MESSAGE;
        } else if (body instanceof ProblemDetail problem && problem.getDetail() != null) {
            message = problem.getDetail();
        } else {
            message = status.getReasonPhrase();
        }
        return ResponseEntity.status(statusCode).headers(headers).body(new RestErrorMessage(status, message));
    }

    /** O tipo fixo mantem o erro em JSON mesmo quando o cliente so aceita outro formato (exportacao em text/csv). */
    private static ResponseEntity<RestErrorMessage> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(new RestErrorMessage(status, message));
    }

    private static ResponseEntity<RestValidationErrorMessage> validationError(List<FieldErrorDTO> errors) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(
                new RestValidationErrorMessage(HttpStatus.BAD_REQUEST, VALIDATION_MESSAGE, errors));
    }
}
