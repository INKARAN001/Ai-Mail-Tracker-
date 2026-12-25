package app.mailtracker.worker.reminders;

import app.mailtracker.common.attention.Attention;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DigestMessageTest {

    static final ZoneId COLOMBO = ZoneId.of("Asia/Colombo");

    static Attention.Item item(Attention.Kind kind, String title) {
        return new Attention.Item(kind, UUID.randomUUID(), null, "Kestrel", null, title,
                Instant.parse("2026-12-21T04:00:00Z"));
    }

    @Test
    void theSubjectCountsWhatNeedsAttention() {
        assertThat(DigestMessage.subject(List.of(item(Attention.Kind.BOUNCE, "x"))))
                .isEqualTo("Ai Mail Tracker: 1 thing needs your attention today");
        assertThat(DigestMessage.subject(List.of(item(Attention.Kind.BOUNCE, "x"), item(Attention.Kind.BOUNCE, "y"))))
                .isEqualTo("Ai Mail Tracker: 2 things need your attention today");
    }

    @Test
    void onlySectionsWithSomethingInThemAreShown() {
        String body = DigestMessage.body(List.of(item(Attention.Kind.BOUNCE, "An email to Kestrel was not delivered")),
                COLOMBO, LocalTime.of(7, 30), "");

        assertThat(body).contains("NOT DELIVERED", "- An email to Kestrel was not delivered (21 Dec). Check the address")
                .doesNotContain("DEADLINES", "NO REPLY")
                .contains("mark things done or snooze them.\n");
    }

    @Test
    void theSubjectHeaderIsSafeForAnyCharacters() {
        String message = DigestMessage.build("me@example.com", List.of(item(Attention.Kind.BOUNCE, "Café Ltd")),
                COLOMBO, LocalTime.of(7, 30), Instant.parse("2026-12-25T02:00:00Z"), "");

        assertThat(message).contains("Subject: =?UTF-8?B?", "Date: Fri, 25 Dec 2026 07:30:00 +0530")
                .doesNotContain("Café"); // the body is base64, so no raw non-ASCII bytes in the message
    }
}
