package app.mailtracker.worker.ai;

import app.mailtracker.common.domain.Stage;
import app.mailtracker.worker.ai.AccuracyLabels.Label;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccuracyLabelsTest {

    static final String HEADER = "gmail_message_id,category,priority,needs_action,company,stage,notes\n";

    @Test
    void readsEachRowAndTreatsBlankCompanyAndStageAsNone() {
        List<Label> labels = AccuracyLabels.parse(HEADER
                + "m1,APPLICATION,3,false,Acme (Pvt) Ltd,APPLIED,\n"
                + "m2,job_alert,1,FALSE,,,\n");

        assertThat(labels).containsExactly(
                new Label("m1", Classification.Category.APPLICATION, 3, false, "Acme (Pvt) Ltd", Stage.APPLIED),
                new Label("m2", Classification.Category.JOB_ALERT, 1, false, null, null));
        assertThat(labels.get(0).aboutAnApplication()).isTrue();
        assertThat(labels.get(1).aboutAnApplication()).isFalse();
    }

    @Test
    void quotedFieldsMayHoldCommasQuotesAndLineBreaks() {
        List<Label> labels = AccuracyLabels.parse("\uFEFF" + HEADER.replace("\n", "\r\n")
                + "m1,NOTIFICATION,3,false,\"Foo, Bar & Co\",,\"says \"\"hi\"\",\nsecond line\"\r\n"
                + "\r\n"
                + "m2,PERSON,4,true,,,\r\n");

        assertThat(labels).extracting(Label::gmailMessageId).containsExactly("m1", "m2");
        assertThat(labels.getFirst().company()).isEqualTo("Foo, Bar & Co");
    }

    @Test
    void columnsMayComeInAnyOrder() {
        List<Label> labels = AccuracyLabels.parse("notes,stage,company,needs_action,priority,category,gmail_message_id\n"
                + "x,REJECTED,Acme,false,4,APPLICATION,m1\n");

        assertThat(labels.getFirst().stage()).isEqualTo(Stage.REJECTED);
        assertThat(labels.getFirst().priority()).isEqualTo(4);
    }

    @Test
    void aMistakeInTheFileNamesTheLine() {
        assertThatThrownBy(() -> AccuracyLabels.parse(HEADER + "m1,APPLICATION,3,false,,,\nm2,NEWSLETTER,1,false,,,\n"))
                .hasMessage("Line 3: unknown category \"NEWSLETTER\"");
        assertThatThrownBy(() -> AccuracyLabels.parse(HEADER + "m1,PERSON,9,true,,,\n"))
                .hasMessageContaining("Line 2: priority must be 1 to 5");
        assertThatThrownBy(() -> AccuracyLabels.parse(HEADER + "m1,PERSON,4,yes,,,\n"))
                .hasMessageContaining("needs_action must be true or false");
        assertThatThrownBy(() -> AccuracyLabels.parse("gmail_message_id,category,priority\nm1,PERSON,4\n"))
                .hasMessage("The labels file has no needs_action column");
    }
}
