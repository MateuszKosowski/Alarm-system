package pl.schoolalarm.backend.service;

public class InvalidJoinCodeException extends RuntimeException {

    public InvalidJoinCodeException() {
        super("Invalid or expired join code");
    }
}
