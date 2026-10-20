package pl.schoolalarm.backend.controller;

import java.util.Arrays;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import pl.schoolalarm.backend.dto.ApiError;
import pl.schoolalarm.backend.service.InvalidJoinCodeException;
import pl.schoolalarm.backend.service.InvalidTeacherDetailsException;
import pl.schoolalarm.backend.service.MembershipApiException;

@RestControllerAdvice(assignableTypes = {DeviceController.class, MembershipInvitationController.class})
public class DeviceApiExceptionHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceApiExceptionHandler.class);

    @ExceptionHandler(MembershipApiException.class)
    public ResponseEntity<ApiError> membershipRejected(MembershipApiException exception) {
        return ResponseEntity.status(exception.status())
                .body(new ApiError(exception.code(), exception.getMessage()));
    }

    @ExceptionHandler(InvalidJoinCodeException.class)
    public ResponseEntity<ApiError> invalidJoinCode() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ApiError("INVALID_JOIN_CODE", "Kod dołączenia jest nieprawidłowy lub wygasł."));
    }

    @ExceptionHandler(InvalidTeacherDetailsException.class)
    public ResponseEntity<ApiError> invalidTeacherDetails() {
        return ResponseEntity.badRequest()
                .body(new ApiError("INVALID_TEACHER_DETAILS",
                        "Podaj poprawne imię i nazwisko."));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<ApiError> invalidRequest() {
        return ResponseEntity.badRequest()
                .body(new ApiError("INVALID_REQUEST", "Podaj poprawny kod dołączenia i platformę."));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiError> requestRejected(ResponseStatusException exception) {
        if (exception.getStatusCode().value() == HttpStatus.BAD_REQUEST.value()) {
            return invalidRequest();
        }
        return ResponseEntity.status(exception.getStatusCode())
                .body(new ApiError("REQUEST_REJECTED", "Nie można wykonać tego żądania."));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> serverError(Exception exception) {
        String origin = Arrays.stream(exception.getStackTrace())
                .filter(frame -> frame.getClassName().startsWith("pl.schoolalarm.backend."))
                .findFirst().map(StackTraceElement::toString).orElse("unknown");
        Throwable cause = exception.getCause();
        LOGGER.error("Device API request failed: exceptionType={}, causeType={}, origin={}",
                exception.getClass().getName(), cause == null ? "none" : cause.getClass().getName(), origin);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ApiError("SERVER_ERROR", "Nie można teraz wykonać tego żądania."));
    }
}
