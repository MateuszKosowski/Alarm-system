package pl.schoolalarm.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class SchoolForm {

    @NotBlank(message = "Podaj nazwę szkoły.")
    @Size(max = 255, message = "Nazwa szkoły może mieć najwyżej 255 znaków.")
    private String name;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name == null ? null : name.strip();
    }
}
