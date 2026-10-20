package pl.schoolalarm.backend.controller;

import java.util.Arrays;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import pl.schoolalarm.backend.dto.ApiError;
import pl.schoolalarm.backend.service.PushApiException;

@RestControllerAdvice(assignableTypes = {DevicePushController.class, SchoolAlarmController.class})
public class DevicePushExceptionHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger(DevicePushExceptionHandler.class);

    @ExceptionHandler(PushApiException.class)
    public ResponseEntity<ApiError> rejected(PushApiException exception) {
        ResponseEntity.BodyBuilder response = ResponseEntity.status(exception.status())
                .cacheControl(CacheControl.noStore());
        if (exception.retryAfterSeconds() > 0) {
            response.header(HttpHeaders.RETRY_AFTER, Long.toString(exception.retryAfterSeconds()));
        }
        if (exception.status() == 401) {
            response.header(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
        return response.body(new ApiError(exception.code(), exception.getMessage()));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<ApiError> invalidRequest() {
        return ResponseEntity.badRequest().cacheControl(CacheControl.noStore())
                .body(new ApiError("INVALID_REQUEST", "Podaj poprawne dane żądania."));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiError> unsupportedContentType() {
        return ResponseEntity.status(415).cacheControl(CacheControl.noStore())
                .body(new ApiError("INVALID_CONTENT_TYPE", "Wymagany jest format application/json."));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> serverError(Exception exception) {
        String origin = Arrays.stream(exception.getStackTrace())
                .filter(frame -> frame.getClassName().startsWith("pl.schoolalarm.backend."))
                .findFirst().map(StackTraceElement::toString).orElse("unknown");
        Throwable cause = exception.getCause();
        LOGGER.error("Push API request failed: exceptionType={}, causeType={}, origin={}",
                exception.getClass().getName(), cause == null ? "none" : cause.getClass().getName(), origin);
        return ResponseEntity.internalServerError().cacheControl(CacheControl.noStore())
                .body(new ApiError("SERVER_ERROR", "Nie można teraz wykonać tego żądania."));
    }
}
