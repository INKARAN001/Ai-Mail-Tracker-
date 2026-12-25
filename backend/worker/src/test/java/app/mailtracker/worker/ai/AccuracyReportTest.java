package app.mailtracker.worker.ai;

import app.mailtracker.common.domain.Stage;
import app.mailtracker.worker.ai.AccuracyLabels.Label;
import app.mailtracker.worker.ai.AccuracyReport.How;
import app.mailtracker.worker.ai.AccuracyReport.Outcome;
import app.mailtracker.worker.ai.AccuracyReport.Score;
import app.mailtracker.worker.ai.Classification.Category;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AccuracyReportTest {

    static Label label(String id, Category category, int priority, boolean action, String company, Stage stage) {
        return new Label(id, category, priority, action, company, stage);
    }

    static Classification got(Category category, int priority, boolean action, String company, Stage stage) {
        Classification.Application app = company == null && stage == null ? null
                : new Classification.Application(company, null, stage, null);
        return new Classification(category, priority, "r", action, false, "summary", app, List.of(), "AI");
    }

    static Outcome ai(Label label, Classification got) {
        return new Outcome(label, How.AI, got, null, "subject");
    }

    static Score score(AccuracyReport report, String name) {
        return report.scores().stream().filter(s -> s.name().equals(name)).findFirst().orElseThrow();
    }

    @Test
    void scoresEachFieldAndChecksTheTargets() {
        AccuracyReport report = new AccuracyReport(List.of(
                ai(label("m1", Category.APPLICATION, 3, false, "3CS", Stage.APPLIED),
                        got(Category.APPLICATION, 4, false, "3CS Technologies (Pvt) Ltd", Stage.APPLIED)),
                ai(label("m2", Category.JOB_ALERT, 1, false, null, null),
                        got(Category.PROMOTION, 1, false, null, null)),
                ai(label("m3", Category.PERSON, 4, true, null, null),
                        got(Category.PERSON, 2, false, null, null)),
                ai(label("m4", Category.APPLICATION, 4, false, "Acme", Stage.REJECTED),
                        got(Category.APPLICATION, 4, false, "Globex", Stage.INTERVIEW))));

        assertThat(score(report, "Category")).isEqualTo(new Score("Category", 3, 4, 90));
        assertThat(score(report, "Category").verdict()).isEqualTo("below 90%");
        assertThat(score(report, "Priority within 1").right()).isEqualTo(3);
        assertThat(score(report, "Priority exact").right()).isEqualTo(2);
        assertThat(score(report, "Needs action").right()).isEqualTo(3);
        // "3CS" and "3CS Technologies (Pvt) Ltd" are the same company; Acme and Globex are not.
        assertThat(score(report, "Company (applications)")).isEqualTo(new Score("Company (applications)", 1, 2, 95));
        assertThat(score(report, "Stage (applications)").right()).isEqualTo(1);
    }

    @Test
    void anEmailThatCouldNotBeSortedCountsAsWrongAndOneGoneFromGmailIsNotCounted() {
        Outcome unsorted = new Outcome(label("m1", Category.PERSON, 4, true, null, null), How.UNSORTED, null,
                "refusal", "s");
        AccuracyReport report = new AccuracyReport(List.of(
                unsorted,
                new Outcome(label("m2", Category.ORDER, 2, false, null, null), How.GONE, null, "not in Gmail", null),
                new Outcome(label("m3", Category.JOB_ALERT, 1, false, null, null), How.RULE,
                        got(Category.JOB_ALERT, 1, false, null, null), null, "s")));

        assertThat(score(report, "Category")).isEqualTo(new Score("Category", 1, 2, 90));
        assertThat(score(report, "Company (applications)").total()).isZero();
        assertThat(AccuracyReport.mistakes(unsorted)).containsExactly("could not be sorted (refusal)");

        String text = report.text("claude-haiku-5-5");
        assertThat(text).contains("AI accuracy on 2 labelled emails (model claude-haiku-5-5)")
                .contains("Sorted by fixed rules: 1, by the AI: 0, could not be sorted: 1")
                .contains("no longer in Gmail (not counted): 1")
                .contains("m1  could not be sorted (refusal)")
                .doesNotContain("m3  ");
    }

    @Test
    void theMistakeListSaysWhatWasExpectedAndWhatCameBack() {
        Outcome o = ai(label("m1", Category.APPLICATION, 5, true, "Acme", Stage.INTERVIEW),
                got(Category.NOTIFICATION, 2, false, null, null));

        assertThat(AccuracyReport.mistakes(o)).containsExactly(
                "category APPLICATION -> NOTIFICATION", "priority 5 -> 2", "needs action true -> false",
                "company \"Acme\" -> \"\"", "stage INTERVIEW -> null");
    }

    @Test
    void theDetailsFileQuotesCommasAndDefusesSpreadsheetFormulas() {
        Outcome o = new Outcome(label("m1", Category.PERSON, 4, true, null, null), How.AI,
                got(Category.PERSON, 4, true, null, null), null, "=HYPERLINK(\"x\"), hi");

        String csv = new AccuracyReport(List.of(o)).csv();

        assertThat(csv.lines().toList().get(1))
                .startsWith("m1,ai,true,PERSON,PERSON,4,4,true,true,,,,,")
                .contains("\"'=HYPERLINK(\"\"x\"\"), hi\"");
    }
}
