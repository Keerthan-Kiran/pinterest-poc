package com.bloomsocial.pinterest.exception;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Renders every failure in the same envelope the BloomSocial frontend already parses:
 * {@code {status, error, message, code, provider, reconnectRequired, timestamp, path}}.
 *
 * <p>{@code reconnectRequired} is the important one — the frontend uses it to tell "this channel
 * needs reconnecting" apart from "your session expired", and only the former should be handled
 * locally by the page rather than logging the user out.
 */
@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    private static final String PROVIDER = "PINTEREST";

    @ExceptionHandler(PinterestApiException.class)
    public ResponseEntity<Map<String, Object>> handlePinterestApi(PinterestApiException ex,
                                                                  HttpServletRequest request) {
        log.warn("Pinterest API error [{} code={}]: {}", ex.getStatus(), ex.getPinterestCode(), ex.getMessage());
        Map<String, Object> body = envelope(ex.getStatus(), ex.getMessage(), request);
        body.put("code", ex.getPinterestCode());
        body.put("reconnectRequired", ex.isReconnectRequired());
        return ResponseEntity.status(ex.getStatus()).body(body);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidation(MethodArgumentNotValidException ex,
                                                                HttpServletRequest request) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return ResponseEntity.badRequest()
                .body(envelope(HttpStatus.BAD_REQUEST, message.isBlank() ? "Invalid request" : message, request));
    }

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    public ResponseEntity<Map<String, Object>> handleBadRequest(RuntimeException ex,
                                                                HttpServletRequest request) {
        log.warn("Bad Pinterest request: {}", ex.getMessage());
        return ResponseEntity.badRequest().body(envelope(HttpStatus.BAD_REQUEST, ex.getMessage(), request));
    }

    /**
     * Spring's own routing failures — unknown path, wrong HTTP method, unsupported content type.
     *
     * <p>These carry the status they deserve on {@link ErrorResponse}, and without this branch the
     * catch-all below would flatten every one of them into a 500. That is worse than cosmetic: a
     * mistyped URL reports itself as a server crash, which sends you debugging the wrong thing.
     */
    @ExceptionHandler({
            NoResourceFoundException.class,
            HttpRequestMethodNotSupportedException.class,
            HttpMediaTypeNotSupportedException.class,
            ErrorResponseException.class})
    public ResponseEntity<Map<String, Object>> handleRoutingFailure(Exception ex,
                                                                    HttpServletRequest request) {
        HttpStatus status = ex instanceof ErrorResponse response
                ? HttpStatus.valueOf(response.getStatusCode().value())
                : HttpStatus.INTERNAL_SERVER_ERROR;
        log.warn("No handler for {} {}: {}", request.getMethod(), request.getRequestURI(), ex.getMessage());
        return ResponseEntity.status(status).body(envelope(status, ex.getMessage(), request));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("Unhandled error on {}: {}", request.getRequestURI(), ex.getMessage(), ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(envelope(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong", request));
    }

    private Map<String, Object> envelope(HttpStatus status, String message, HttpServletRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status.value());
        body.put("error", status.getReasonPhrase());
        body.put("message", message);
        body.put("provider", PROVIDER);
        body.put("timestamp", Instant.now().toString());
        body.put("path", request.getRequestURI());
        return body;
    }
}
