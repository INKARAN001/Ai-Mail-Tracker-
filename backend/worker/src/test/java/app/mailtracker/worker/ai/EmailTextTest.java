package app.mailtracker.worker.ai;

import app.mailtracker.worker.gmail.GmailClient.Body;
import app.mailtracker.worker.gmail.GmailClient.Payload;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EmailTextTest {

    private static Payload part(String mimeType, String content) {
        String data = Base64.getUrlEncoder().withoutPadding().encodeToString(content.getBytes(StandardCharsets.UTF_8));
        return new Payload(mimeType, List.of(), new Body(data), null);
    }

    private static Payload multipart(Payload... parts) {
        return new Payload("multipart/alternative", List.of(), new Body(null), List.of(parts));
    }

    @Test
    void prefersThePlainTextPartAndDropsQuotesAndSignature() {
        String plain = "Hi Jane,\r\n\r\n\r\nPlease  book your interview by Friday.\r\n"
                + "> earlier quoted line\r\n--\r\nAcme Recruiting\r\nwww.acme.com";
        String text = EmailText.clean(multipart(part("text/plain", plain), part("text/html", "<p>ignored</p>")), 2000);
        assertThat(text).isEqualTo("Hi Jane,\n\nPlease book your interview by Friday.");
    }

    @Test
    void stopsAtTheQuotedEarlierMessage() {
        String plain = "Thanks, see you then.\nOn Mon, 21 Dec 2026 at 10:00, Jane <jane@uni.example> wrote:\nOld text";
        assertThat(EmailText.clean(part("text/plain", plain), 2000)).isEqualTo("Thanks, see you then.");
    }

    @Test
    void fallsBackToHtmlWithoutTagsStylesOrEntities() {
        String html = "<html><head><style>p{color:red}</style></head><body><p>Your test is on "
                + "<b>5&nbsp;Jan</b></p><p>Good luck &amp; thanks</p><script>alert(1)</script></body></html>";
        assertThat(EmailText.clean(multipart(part("text/html", html)), 2000))
                .isEqualTo("Your test is on 5 Jan\nGood luck & thanks");
    }

    @Test
    void cutsToTheLimit() {
        assertThat(EmailText.clean(part("text/plain", "a".repeat(5000)), 2000)).hasSize(2000);
    }

    @Test
    void emptyWhenThereIsNoText() {
        assertThat(EmailText.clean(part("image/png", "x"), 2000)).isEmpty();
        assertThat(EmailText.clean(null, 2000)).isEmpty();
    }
}
