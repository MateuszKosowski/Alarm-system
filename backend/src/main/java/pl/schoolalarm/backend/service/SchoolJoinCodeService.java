package pl.schoolalarm.backend.service;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import pl.schoolalarm.backend.config.AdminDisplayProperties;
import pl.schoolalarm.backend.config.JoinCodeProperties;
import pl.schoolalarm.backend.dto.RoleOption;
import pl.schoolalarm.backend.dto.SchoolJoinCodePage;
import pl.schoolalarm.backend.dto.SchoolJoinCodeView;
import pl.schoolalarm.backend.dto.SchoolOption;
import pl.schoolalarm.backend.model.SchoolJoinCodeRecord;
import pl.schoolalarm.backend.repository.SchoolJoinCodeRepository;

@Service
public class SchoolJoinCodeService {

    private final SchoolJoinCodeRepository repository;
    private final JoinCodeProperties properties;
    private final SecureRandom random = new SecureRandom();
    private final DateTimeFormatter dateFormat;

    public SchoolJoinCodeService(SchoolJoinCodeRepository repository, JoinCodeProperties properties,
                                AdminDisplayProperties displayProperties) {
        this.repository = repository;
        this.properties = properties;
        this.dateFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")
                .withZone(displayProperties.getDisplayZone());
    }

    @Transactional(readOnly = true)
    public List<SchoolOption> schools() {
        return repository.schools();
    }

    @Transactional(readOnly = true)
    public List<RoleOption> roles() {
        return repository.roles().stream().map(role -> new RoleOption(role.id(), role.code(), roleLabel(role.code())))
                .toList();
    }

    @Transactional
    public UUID create(UUID schoolId, Short roleId) {
        if (schoolId == null || roleId == null || !repository.schoolExists(schoolId)
                || !repository.joiningRoleExists(roleId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String code = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        Instant expiresAt = createdAt.plus(properties.getTtl());
        return repository.create(schoolId, roleId, code, createdAt, expiresAt);
    }

    @Transactional(readOnly = true)
    public SchoolJoinCodePage page(int requestedPage, int size) {
        if (requestedPage < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        long totalRows = repository.count();
        long totalPages = Math.max(1, (totalRows + size - 1) / size);
        int page = (int) Math.min(requestedPage, totalPages - 1);
        Instant now = Instant.now();
        List<SchoolJoinCodeView> rows = repository.findPage(size, (long) page * size).stream()
                .map(row -> view(row, now)).toList();
        return new SchoolJoinCodePage(rows, page, size, totalRows, totalPages);
    }

    @Transactional(readOnly = true)
    public SchoolJoinCodeView find(UUID id) {
        return view(repository.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND)),
                Instant.now());
    }

    public String ttlLabel() {
        Duration ttl = properties.getTtl();
        StringBuilder label = new StringBuilder();
        long days = ttl.toDays();
        long hours = days >= 2 ? ttl.toHoursPart() : ttl.toHours();
        if (days >= 2) label.append(days).append(" dni ");
        if (hours > 0) label.append(hours).append(" godz. ");
        if (ttl.toMinutesPart() > 0) label.append(ttl.toMinutesPart()).append(" min ");
        if (ttl.toSecondsPart() > 0 || ttl.getNano() > 0 || label.isEmpty()) {
            String seconds = BigDecimal.valueOf(ttl.toSecondsPart()).add(BigDecimal.valueOf(ttl.getNano(), 9))
                    .stripTrailingZeros().toPlainString().replace('.', ',');
            label.append(seconds).append(" s");
        }
        return label.toString().strip();
    }

    private SchoolJoinCodeView view(SchoolJoinCodeRecord row, Instant now) {
        return new SchoolJoinCodeView(row.id(), row.schoolId(), row.schoolName(), row.roleId(),
                roleLabel(row.roleCode()), row.code(), dateFormat.format(row.createdAt()),
                row.expiresAt() == null ? "Bez terminu" : dateFormat.format(row.expiresAt()),
                row.expiresAt() != null && !row.expiresAt().isAfter(now));
    }

    private String roleLabel(String code) {
        return switch (code) {
            case "STUDENT" -> "Uczeń";
            case "TEACHER" -> "Nauczyciel";
            default -> code;
        };
    }
}
