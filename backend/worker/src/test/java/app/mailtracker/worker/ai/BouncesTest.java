package app.mailtracker.worker.ai;

import app.mailtracker.worker.gmail.GmailClient.Body;
import app.mailtracker.worker.gmail.GmailClient.Header;
import app.mailtracker.worker.gmail.GmailClient.Message;
import app.mailtracker.worker.gmail.GmailClient.Payload;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BouncesTest {

    static Message message(List<Header> headers, List<Payload> parts) {
        return new Message("b1", "t1", List.of("INBOX"), "", "0", new Payload("multipart/report", headers, null, parts));
    }

    @Test
    void readsGmailsFailedRecipientsHeader() {
        Message m = message(List.of(new Header("X-Failed-Recipients", "hr@3cs.lk, other@3cs.lk")), null);
        assertThat(Bounces.failedRecipient(m)).contains("hr@3cs.lk");
    }

    @Test
    void fallsBackToTheDeliveryReport() {
        String report = "Reporting-MTA: dns; mx.example\r\n\r\nFinal-Recipient: rfc822; <jobs@acme.lk>\r\nAction: failed\r\n";
        Payload status = new Payload("message/delivery-status", List.of(),
                new Body(Base64.getUrlEncoder().encodeToString(report.getBytes(StandardCharsets.UTF_8))), null);
        assertThat(Bounces.failedRecipient(message(List.of(), List.of(status)))).contains("jobs@acme.lk");
    }

    @Test
    void aSharedDomainDoesNotNameACompany() {
        Classification bounce = FixedRules.match("mailer-daemon@googlemail.com", "Undeliverable").orElseThrow();
        Message toGmail = message(List.of(new Header("X-Failed-Recipients", "recruiter@gmail.com")), null);
        assertThat(Bounces.withBouncedCompany(bounce, toGmail).application()).isNull();
    }
}
