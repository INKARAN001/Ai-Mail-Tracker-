package app.mailtracker.worker.sync;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SenderTest {

    @Test
    void readsQuotedNameAndAddress() {
        assertThat(Sender.parse("\"Doe, Jane\" <Jane@Acme.com>")).isEqualTo(new Sender("jane@acme.com", "Doe, Jane"));
    }

    @Test
    void readsPlainNameAndAddress() {
        assertThat(Sender.parse("Acme Careers <careers@acme.com>")).isEqualTo(new Sender("careers@acme.com", "Acme Careers"));
    }

    @Test
    void readsBareAddress() {
        assertThat(Sender.parse("noreply@acme.com")).isEqualTo(new Sender("noreply@acme.com", null));
        assertThat(Sender.parse("<noreply@acme.com>")).isEqualTo(new Sender("noreply@acme.com", null));
    }

    @Test
    void handlesMissingHeader() {
        assertThat(Sender.parse(null)).isEqualTo(new Sender(null, null));
        assertThat(Sender.parse("  ")).isEqualTo(new Sender(null, null));
    }

    @Test
    void tracksReceivedMailOnly() {
        assertThat(GmailSyncService.tracked(List.of("INBOX", "UNREAD"))).isTrue();
        assertThat(GmailSyncService.tracked(List.of("CATEGORY_UPDATES"))).isTrue(); // archived but received
        assertThat(GmailSyncService.tracked(List.of("SENT", "INBOX"))).isTrue();    // sent to yourself
        assertThat(GmailSyncService.tracked(List.of("SENT"))).isFalse();
        assertThat(GmailSyncService.tracked(List.of("INBOX", "SPAM"))).isFalse();
        assertThat(GmailSyncService.tracked(List.of("DRAFT"))).isFalse();
    }
}
