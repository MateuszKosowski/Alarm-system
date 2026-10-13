package pl.schoolalarm.backend.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

public class SchoolJoinCodeForm {

    @NotNull(message = "Wybierz szkołę.")
    private UUID schoolId;

    @NotNull(message = "Wybierz rolę.")
    private Short roleId;

    public UUID getSchoolId() {
        return schoolId;
    }

    public void setSchoolId(UUID schoolId) {
        this.schoolId = schoolId;
    }

    public Short getRoleId() {
        return roleId;
    }

    public void setRoleId(Short roleId) {
        this.roleId = roleId;
    }
}
