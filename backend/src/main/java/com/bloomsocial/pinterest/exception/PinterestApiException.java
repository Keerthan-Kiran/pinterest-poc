package com.bloomsocial.pinterest.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * A failure that came back from Pinterest itself, carrying enough of the upstream response for the
 * UI to say something useful instead of "500".
 *
 * <p>Pinterest v5 error bodies look like {@code {"code": 2, "message": "Authentication failed."}},
 * where {@code code} is a Pinterest-specific error code unrelated to the HTTP status.
 */
@Getter
public class PinterestApiException extends RuntimeException {

    private final HttpStatus status;
    private final Integer pinterestCode;
    /** True when the stored token is dead and the user must run the connect flow again. */
    private final boolean reconnectRequired;

    public PinterestApiException(HttpStatus status, Integer pinterestCode, String message) {
        this(status, pinterestCode, message, false);
    }

    public PinterestApiException(HttpStatus status, Integer pinterestCode, String message,
                                 boolean reconnectRequired) {
        super(message);
        this.status = status;
        this.pinterestCode = pinterestCode;
        this.reconnectRequired = reconnectRequired;
    }

    /** The account needs reconnecting: refresh failed, or Pinterest rejected the access token. */
    public static PinterestApiException reconnectRequired(String message) {
        return new PinterestApiException(HttpStatus.UNAUTHORIZED, null, message, true);
    }
}
