package app.mailtracker.worker.ai;

import app.mailtracker.common.domain.CompanyNames;
import app.mailtracker.common.domain.Stage;
import app.mailtracker.worker.gmail.GmailClient;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads which address a bounced email could not reach, so the bounce can be put on the card
 * of the company it was sent to. Gmail names it in the X-Failed-Recipients header; other mail
 * servers put it in a delivery report part ("Final-Recipient: rfc822; hr@acme.com").
 */
final class Bounces {

    private static final Pattern FINAL_RECIPIENT =
            Pattern.compile("(?im)^(?:final|original)-recipient:\\s*rfc822;\\s*<?([^\\s<>;]+@[^\\s<>;]+)>?");

    private Bounces() {
    }

    static Optional<String> failedRecipient(GmailClient.Message message) {
        String header = message.header("X-Failed-Recipients");
        if (header != null && !header.isBlank()) {
            return Optional.of(header.split(",")[0].strip());
        }
        String report = EmailText.partText(message.payload(), "message/delivery-status");
        if (report != null) {
            Matcher m = FINAL_RECIPIENT.matcher(report);
            if (m.find()) return Optional.of(m.group(1));
        }
        return Optional.empty();
    }

    /**
     * Adds a NOT_DELIVERED application for the company whose address bounced. Addresses at
     * shared domains (Gmail, job boards) do not name a company, so those stay as they are.
     */
    static Classification withBouncedCompany(Classification bounce, GmailClient.Message message) {
        return failedRecipient(message)
                .flatMap(CompanyNames::companyDomain)
                .map(domain -> bounce.withApplication(
                        new Classification.Application(domain, null, Stage.NOT_DELIVERED, domain)))
                .orElse(bounce);
    }
}
