package app.mailtracker.worker.ai;

import app.mailtracker.worker.ai.Classification.Application;
import app.mailtracker.worker.ai.Classification.Category;
import app.mailtracker.worker.ai.Classification.Deadline;
import app.mailtracker.worker.ai.Classification.DeadlineKind;
import app.mailtracker.common.domain.Stage;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads a sorting result, either the model's JSON answer or the copy kept in emails.ai_json,
 * and checks every field. Email text is untrusted and so is anything the model wrote about it:
 * values outside the allowed sets are dropped or clamped.
 */
public final class ClassificationParser {

    static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int MAX_DEADLINES = 5;

    public static class InvalidOutputException extends Exception {
        InvalidOutputException(String message) {
            super(message);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RawOutput(String source, String category, Integer priority,
                     @JsonProperty("priority_reason") String priorityReason,
                     @JsonProperty("needs_action") Boolean needsAction,
                     @JsonProperty("from_real_person") Boolean fromRealPerson,
                     String summary, RawApplication application, List<RawDeadline> deadlines) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RawApplication(String company, String role, String stage,
                          @JsonProperty("company_domain") String companyDomain) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RawDeadline(String title, @JsonProperty("due_at") String dueAt, String kind) {}

    private ClassificationParser() {
    }

    public static Classification parse(String json) throws InvalidOutputException {
        RawOutput raw;
        try {
            raw = JSON.readValue(json, RawOutput.class);
        } catch (JacksonException e) {
            throw new InvalidOutputException("Not valid JSON");
        }
        Category category = enumOrNull(Category.class, raw.category());
        if (category == null) {
            throw new InvalidOutputException("Unknown category");
        }
        int priority = raw.priority() == null ? 3 : Math.clamp(raw.priority(), 1, 5);
        return new Classification(category, priority, cut(raw.priorityReason(), 200),
                Boolean.TRUE.equals(raw.needsAction()), Boolean.TRUE.equals(raw.fromRealPerson()),
                cut(raw.summary(), 500), application(raw.application()), deadlines(raw.deadlines()),
                "RULE".equals(raw.source()) ? "RULE" : "AI");
    }

    /** The JSON kept in emails.ai_json, in the plan's field names. */
    public static String toJson(Classification c) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("source", c.source());
        out.put("category", c.category().name());
        out.put("priority", c.priority());
        out.put("priority_reason", c.priorityReason());
        out.put("needs_action", c.needsAction());
        out.put("from_real_person", c.fromRealPerson());
        out.put("summary", c.summary());
        if (c.application() == null) {
            out.put("application", null);
        } else {
            Map<String, Object> app = new LinkedHashMap<>();
            app.put("company", c.application().company());
            app.put("role", c.application().role());
            app.put("stage", c.application().stage().name());
            if (c.application().companyDomain() != null) {
                app.put("company_domain", c.application().companyDomain());
            }
            out.put("application", app);
        }
        List<Map<String, Object>> deadlines = new ArrayList<>();
        for (Deadline d : c.deadlines()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("title", d.title());
            m.put("due_at", d.dueAt().toString());
            m.put("kind", d.kind().name());
            deadlines.add(m);
        }
        out.put("deadlines", deadlines);
        return JSON.writeValueAsString(out);
    }

    public static String unsortedJson(String reason) {
        return JSON.writeValueAsString(Map.of("source", "AI", "unsorted", reason));
    }

    private static Application application(RawApplication raw) {
        if (raw == null) return null;
        String company = cut(raw.company(), 200);
        Stage stage = enumOrNull(Stage.class, raw.stage());
        if (company == null || stage == null) return null;
        return new Application(company, cut(raw.role(), 200), stage, cut(raw.companyDomain(), 253));
    }

    private static List<Deadline> deadlines(List<RawDeadline> raw) {
        if (raw == null) return List.of();
        List<Deadline> out = new ArrayList<>();
        for (RawDeadline d : raw) {
            if (d == null || out.size() == MAX_DEADLINES) continue;
            String title = cut(d.title(), 300);
            DeadlineKind kind = enumOrNull(DeadlineKind.class, d.kind());
            OffsetDateTime due = dateTime(d.dueAt());
            if (title != null && kind != null && due != null) {
                out.add(new Deadline(title, due, kind));
            }
        }
        return List.copyOf(out);
    }

    private static OffsetDateTime dateTime(String value) {
        if (value == null) return null;
        try {
            return OffsetDateTime.parse(value.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static <E extends Enum<E>> E enumOrNull(Class<E> type, String value) {
        if (value == null) return null;
        try {
            return Enum.valueOf(type, value.strip());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Trimmed, at most {@code max} characters, and null when empty. */
    private static String cut(String value, int max) {
        if (value == null) return null;
        String v = value.strip();
        if (v.isEmpty()) return null;
        return v.length() <= max ? v : v.substring(0, max);
    }
}
