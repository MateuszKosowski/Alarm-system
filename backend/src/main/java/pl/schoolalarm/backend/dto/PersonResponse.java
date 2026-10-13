package pl.schoolalarm.backend.dto;

import java.util.UUID;

import pl.schoolalarm.backend.model.PersonRecord;

public record PersonResponse(UUID personId, String firstName, String lastName) {

    public static PersonResponse from(PersonRecord person) {
        return person == null ? null
                : new PersonResponse(person.id(), person.firstName(), person.lastName());
    }

    @Override
    public String toString() {
        return "PersonResponse[personId=" + personId
                + ", firstName=REDACTED, lastName=REDACTED]";
    }
}
