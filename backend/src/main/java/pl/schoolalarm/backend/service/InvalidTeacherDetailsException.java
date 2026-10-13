package pl.schoolalarm.backend.service;

public class InvalidTeacherDetailsException extends RuntimeException {

    public InvalidTeacherDetailsException() {
        super("Invalid teacher details");
    }
}
