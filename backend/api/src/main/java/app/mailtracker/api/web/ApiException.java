package app.mailtracker.api.web;

import org.springframework.http.HttpStatus;

/** Thrown by controllers; rendered as {"code","message"} by {@link ApiErrorHandler}. */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() { return status; }
    public String code() { return code; }
}
