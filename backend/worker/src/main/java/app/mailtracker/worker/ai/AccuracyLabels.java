package app.mailtracker.worker.ai;

import app.mailtracker.common.domain.Stage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads the hand-labelled emails in {@code ai-testset/data/labels.csv}. The columns are
 * described in {@code ai-testset/README.md}; a field with a comma in it is in double quotes.
 */
final class AccuracyLabels {

    /** What a person decided one email is. Blank company or stage is {@code null}. */
    record Label(String gmailMessageId, Classification.Category category, int priority, boolean needsAction,
                 String company, Stage stage) {

        /** Whether the email is about a job application, so company and stage are scored. */
        boolean aboutAnApplication() {
            return stage != null;
        }
    }

    private static final List<String> COLUMNS =
            List.of("gmail_message_id", "category", "priority", "needs_action", "company", "stage");

    private AccuracyLabels() {}

    static List<Label> read(Path file) throws IOException {
        return parse(Files.readString(file, StandardCharsets.UTF_8));
    }

    static List<Label> parse(String csv) {
        List<List<String>> rows = rows(csv.startsWith("\uFEFF") ? csv.substring(1) : csv);
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("The labels file is empty");
        }
        List<String> header = rows.getFirst().stream().map(h -> h.strip().toLowerCase(Locale.ROOT)).toList();
        int[] at = new int[COLUMNS.size()];
        for (int i = 0; i < COLUMNS.size(); i++) {
            at[i] = header.indexOf(COLUMNS.get(i));
            if (at[i] < 0) {
                throw new IllegalArgumentException("The labels file has no " + COLUMNS.get(i) + " column");
            }
        }
        List<Label> labels = new ArrayList<>();
        for (int r = 1; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            String id = field(row, at[0]);
            if (id == null) {
                continue; // blank line
            }
            int line = r + 1;
            labels.add(new Label(id,
                    parseEnum(Classification.Category.class, field(row, at[1]), "category", line, false),
                    parsePriority(field(row, at[2]), line),
                    parseBoolean(field(row, at[3]), line),
                    field(row, at[4]),
                    parseEnum(Stage.class, field(row, at[5]), "stage", line, true)));
        }
        return labels;
    }

    private static String field(List<String> row, int index) {
        if (index >= row.size()) return null;
        String value = row.get(index).strip();
        return value.isEmpty() ? null : value;
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value, String column, int line,
                                                   boolean blankAllowed) {
        if (value == null) {
            if (blankAllowed) return null;
            throw new IllegalArgumentException("Line " + line + ": " + column + " is blank");
        }
        try {
            return Enum.valueOf(type, value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Line " + line + ": unknown " + column + " \"" + value + "\"");
        }
    }

    private static int parsePriority(String value, int line) {
        try {
            int p = Integer.parseInt(value);
            if (p >= 1 && p <= 5) return p;
        } catch (NumberFormatException | NullPointerException e) {
            // reported below
        }
        throw new IllegalArgumentException("Line " + line + ": priority must be 1 to 5, not \"" + value + "\"");
    }

    private static boolean parseBoolean(String value, int line) {
        if ("true".equalsIgnoreCase(value)) return true;
        if ("false".equalsIgnoreCase(value)) return false;
        throw new IllegalArgumentException("Line " + line + ": needs_action must be true or false, not \""
                + value + "\"");
    }

    /** Splits CSV text into rows of fields: quoted fields may hold commas, quotes ("") and line breaks. */
    private static List<List<String>> rows(String csv) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < csv.length(); i++) {
            char c = csv.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < csv.length() && csv.charAt(i + 1) == '"') {
                    field.append('"');
                    i++;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    field.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                row.add(field.toString());
                field.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < csv.length() && csv.charAt(i + 1) == '\n') i++;
                row.add(field.toString());
                field.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
            } else {
                field.append(c);
            }
        }
        if (field.length() > 0 || !row.isEmpty()) {
            row.add(field.toString());
            rows.add(row);
        }
        return rows;
    }
}
