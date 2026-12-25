package app.mailtracker.worker.ai;

import app.mailtracker.worker.ai.Classification.Category;
import app.mailtracker.worker.ai.Classification.DeadlineKind;
import app.mailtracker.worker.ai.Classification.Stage;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClassificationParserTest {

    static final String PLAN_EXAMPLE = """
            {"category":"APPLICATION","priority":4,"priority_reason":"Company replied about your application",
             "needs_action":true,"from_real_person":true,
             "summary":"Ultra Aluminium confirmed receipt of the Software Engineering Intern application.",
             "application":{"company":"Ultra Aluminium","role":"Software Engineering Intern","stage":"APPLIED"},
             "deadlines":[{"title":"Online assessment","due_at":"2027-01-05T17:00:00+05:30","kind":"TEST"}]}
            """;

    @Test
    void readsThePlanExample() throws Exception {
        Classification c = ClassificationParser.parse(PLAN_EXAMPLE);

        assertThat(c.category()).isEqualTo(Category.APPLICATION);
        assertThat(c.priority()).isEqualTo(4);
        assertThat(c.needsAction()).isTrue();
        assertThat(c.application().company()).isEqualTo("Ultra Aluminium");
        assertThat(c.application().stage()).isEqualTo(Stage.APPLIED);
        assertThat(c.deadlines()).singleElement().satisfies(d -> {
            assertThat(d.kind()).isEqualTo(DeadlineKind.TEST);
            assertThat(d.dueAt()).isEqualTo(OffsetDateTime.parse("2027-01-05T17:00:00+05:30"));
        });
        assertThat(c.source()).isEqualTo("AI");
    }

    @Test
    void clampsPriorityAndDropsValuesOutsideTheAllowedSets() throws Exception {
        Classification c = ClassificationParser.parse("""
                {"category":"PERSON","priority":9,"priority_reason":"  ","needs_action":null,
                 "application":{"company":"Acme","role":null,"stage":"HIRED"},
                 "deadlines":[{"title":"Call","due_at":"next week","kind":"INTERVIEW"},
                              {"title":"Form","due_at":"2027-01-02T23:59:00Z","kind":"PARTY"}]}
                """);

        assertThat(c.priority()).isEqualTo(5);
        assertThat(c.priorityReason()).isNull();
        assertThat(c.needsAction()).isFalse();
        assertThat(c.application()).isNull();
        assertThat(c.deadlines()).isEmpty();
    }

    @Test
    void rejectsAnUnknownCategoryOrBrokenJson() {
        assertThatThrownBy(() -> ClassificationParser.parse("{\"category\":\"SPAMMY\",\"priority\":1}"))
                .isInstanceOf(ClassificationParser.InvalidOutputException.class);
        assertThatThrownBy(() -> ClassificationParser.parse("{not json"))
                .isInstanceOf(ClassificationParser.InvalidOutputException.class);
    }

    @Test
    void storesTheResultInThePlanFieldNames() throws Exception {
        String json = ClassificationParser.toJson(ClassificationParser.parse(PLAN_EXAMPLE));

        assertThat(json).contains("\"source\":\"AI\"", "\"priority_reason\":", "\"stage\":\"APPLIED\"",
                "\"due_at\":\"2027-01-05T17:00+05:30\"");
    }
}
