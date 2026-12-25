package app.mailtracker.worker.ai;

import app.mailtracker.common.domain.CompanyNames;
import app.mailtracker.common.domain.Stage;
import app.mailtracker.worker.ai.AccuracyLabels.Label;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Compares what the sorter said about each labelled email with the label, and scores it
 * against the plan's targets: 90% category, 85% priority within one point, 95% company.
 */
final class AccuracyReport {

    enum How { RULE, AI, UNSORTED, GONE }

    /**
     * One labelled email and what the sorter made of it. {@code got} is null when it could not
     * be sorted (UNSORTED: counted as wrong) or is no longer in Gmail (GONE: not counted).
     */
    record Outcome(Label label, How how, Classification got, String note, String subject) {

        Classification.Category category() { return got == null ? null : got.category(); }

        String company() {
            return got == null || got.application() == null ? null : got.application().company();
        }

        Stage stage() {
            return got == null || got.application() == null ? null : got.application().stage();
        }

        boolean categoryRight() { return label.category() == category(); }

        boolean priorityWithinOne() { return got != null && Math.abs(got.priority() - label.priority()) <= 1; }

        boolean priorityExact() { return got != null && got.priority() == label.priority(); }

        boolean needsActionRight() { return got != null && got.needsAction() == label.needsAction(); }

        boolean stageRight() { return label.stage() == stage(); }

        /** Same company: the same name once "Pvt Ltd" and the like are dropped, or the same first word. */
        boolean companyRight() {
            String want = label.company();
            String have = company();
            if (want == null || have == null) return want == null && have == null;
            String a = CompanyNames.key(want);
            String b = CompanyNames.key(have);
            return a.equals(b) || CompanyNames.compatible(a, b);
        }

        boolean allRight() {
            return categoryRight() && priorityWithinOne() && needsActionRight()
                    && (!label.aboutAnApplication() || (companyRight() && stageRight()));
        }
    }

    record Score(String name, int right, int total, Integer targetPercent) {
        int percent() { return total == 0 ? 0 : Math.round(100f * right / total); }

        String verdict() {
            if (targetPercent == null || total == 0) return "";
            return percent() >= targetPercent ? "meets " + targetPercent + "%" : "below " + targetPercent + "%";
        }
    }

    private final List<Outcome> outcomes;
    private final List<Outcome> counted;

    AccuracyReport(List<Outcome> outcomes) {
        this.outcomes = List.copyOf(outcomes);
        this.counted = outcomes.stream().filter(o -> o.how() != How.GONE).toList();
    }

    List<Score> scores() {
        List<Outcome> applications = counted.stream().filter(o -> o.label().aboutAnApplication()).toList();
        return List.of(
                score("Category", counted, Outcome::categoryRight, 90),
                score("Priority within 1", counted, Outcome::priorityWithinOne, 85),
                score("Priority exact", counted, Outcome::priorityExact, null),
                score("Needs action", counted, Outcome::needsActionRight, null),
                score("Company (applications)", applications, Outcome::companyRight, 95),
                score("Stage (applications)", applications, Outcome::stageRight, null));
    }

    private static Score score(String name, List<Outcome> of, Predicate<Outcome> right, Integer target) {
        return new Score(name, (int) of.stream().filter(right).count(), of.size(), target);
    }

    long count(How how) {
        return outcomes.stream().filter(o -> o.how() == how).count();
    }

    /** The summary printed at the end of a run. Message ids only, no email content. */
    String text(String model) {
        StringBuilder out = new StringBuilder();
        out.append(String.format(Locale.ROOT, "%nAI accuracy on %d labelled emails (model %s)%n%n",
                counted.size(), model));
        for (Score s : scores()) {
            out.append(String.format(Locale.ROOT, "  %-24s %3d/%-3d %4d%%   %s%n",
                    s.name(), s.right(), s.total(), s.percent(), s.verdict()));
        }
        out.append(String.format(Locale.ROOT, "%n  Sorted by fixed rules: %d, by the AI: %d, could not be sorted: %d",
                count(How.RULE), count(How.AI), count(How.UNSORTED)));
        if (count(How.GONE) > 0) {
            out.append(String.format(Locale.ROOT, ", no longer in Gmail (not counted): %d", count(How.GONE)));
        }
        out.append(String.format(Locale.ROOT, "%n%n  Category, by label:%n"));
        Map<Classification.Category, int[]> byCategory = new EnumMap<>(Classification.Category.class);
        for (Outcome o : counted) {
            int[] tally = byCategory.computeIfAbsent(o.label().category(), c -> new int[2]);
            tally[1]++;
            if (o.categoryRight()) tally[0]++;
        }
        byCategory.forEach((category, tally) -> out.append(String.format(Locale.ROOT, "    %-14s %d/%d%n",
                category, tally[0], tally[1])));

        List<Outcome> misses = counted.stream().filter(o -> !o.allRight()).toList();
        if (!misses.isEmpty()) {
            out.append(String.format(Locale.ROOT, "%n  Emails with a mistake (%d):%n", misses.size()));
            for (Outcome o : misses) {
                out.append("    ").append(o.label().gmailMessageId()).append("  ").append(String.join("; ", mistakes(o)))
                        .append(System.lineSeparator());
            }
        }
        return out.toString();
    }

    static List<String> mistakes(Outcome o) {
        List<String> list = new ArrayList<>();
        if (o.how() == How.UNSORTED) {
            list.add("could not be sorted (" + o.note() + ")");
            return list;
        }
        Label l = o.label();
        if (!o.categoryRight()) list.add("category " + l.category() + " -> " + o.category());
        if (!o.priorityWithinOne()) list.add("priority " + l.priority() + " -> " + o.got().priority());
        if (!o.needsActionRight()) list.add("needs action " + l.needsAction() + " -> " + o.got().needsAction());
        if (l.aboutAnApplication()) {
            if (!o.companyRight()) list.add("company \"" + blank(l.company()) + "\" -> \"" + blank(o.company()) + "\"");
            if (!o.stageRight()) list.add("stage " + l.stage() + " -> " + o.stage());
        }
        return list;
    }

    /** Every email side by side, for working out why the AI got one wrong. Kept in the git-ignored data folder. */
    String csv() {
        StringBuilder out = new StringBuilder(
                "gmail_message_id,sorted_by,all_right,category,got_category,priority,got_priority,needs_action,"
                        + "got_needs_action,company,got_company,stage,got_stage,subject,got_summary,note\n");
        for (Outcome o : outcomes) {
            Label l = o.label();
            Classification g = o.got();
            out.append(String.join(",",
                    cell(l.gmailMessageId()), cell(o.how().name().toLowerCase(Locale.ROOT)),
                    cell(o.how() == How.GONE ? "" : String.valueOf(o.allRight())),
                    cell(l.category()), cell(o.category()),
                    cell(l.priority()), cell(g == null ? null : g.priority()),
                    cell(l.needsAction()), cell(g == null ? null : g.needsAction()),
                    cell(l.company()), cell(o.company()),
                    cell(l.stage()), cell(o.stage()),
                    cell(o.subject()), cell(g == null ? null : g.summary()), cell(o.note()))).append('\n');
        }
        return out.toString();
    }

    private static String blank(String s) {
        return s == null ? "" : s;
    }

    private static String cell(Object value) {
        String s = Objects.toString(value, "");
        // A leading = + - @ would run as a formula when the file is opened in a spreadsheet.
        if (!s.isEmpty() && "=+-@".indexOf(s.charAt(0)) >= 0) s = "'" + s;
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            s = "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }
}
