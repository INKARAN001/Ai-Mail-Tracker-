package app.mailtracker.common.domain;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * How emails are matched to board cards: a company name without legal suffixes or punctuation,
 * and the company's own email domain (never a job board's, an applicant tracking system's or a
 * free mail provider's).
 */
public final class CompanyNames {

    private static final Set<String> LEGAL_SUFFIXES = Set.of(
            "ltd", "limited", "pvt", "private", "inc", "incorporated", "llc", "llp", "plc", "corp",
            "corporation", "co", "company", "gmbh", "ag", "sa", "bv", "pte", "pty", "srl");

    /** Mail-sending subdomains: careers.acme.com and acme.com are the same company. */
    private static final Set<String> SENDING_SUBDOMAINS = Set.of(
            "mail", "email", "e", "careers", "career", "jobs", "job", "hr", "recruiting", "recruitment",
            "talent", "hiring", "notifications", "notification", "info", "news", "noreply", "no-reply");

    /** Domains that send mail on behalf of many companies, so they say nothing about which one. */
    private static final Set<String> SHARED_DOMAINS = Set.of(
            // Free mail
            "gmail.com", "googlemail.com", "yahoo.com", "ymail.com", "outlook.com", "hotmail.com", "live.com",
            "msn.com", "icloud.com", "me.com", "aol.com", "proton.me", "protonmail.com", "zoho.com", "gmx.com",
            // Job boards
            "linkedin.com", "indeed.com", "glassdoor.com", "monster.com", "ziprecruiter.com", "itpro.lk",
            "topjobs.lk", "rooster.jobs", "xpress.jobs", "jobstreet.com", "naukri.com", "wellfound.com",
            // Applicant tracking and assessment systems
            "myworkday.com", "myworkdayjobs.com", "workday.com", "greenhouse.io", "greenhouse-mail.io",
            "lever.co", "smartrecruiters.com", "icims.com", "taleo.net", "successfactors.com",
            "successfactors.eu", "workable.com", "workablemail.com", "bamboohr.com", "ashbyhq.com",
            "jobvite.com", "zohorecruit.com", "recruitee.com", "teamtailor.com", "teamtailor-mail.com",
            "breezy.hr", "personio.de", "personio.com", "hirevue.com", "hackerrank.com",
            "hackerrankforwork.com", "codility.com", "testgorilla.com", "mettl.com", "hackerearth.com",
            // Calendar, meeting and bulk mail services
            "google.com", "microsoft.com", "zoom.us", "calendly.com", "sendgrid.net", "mailchimp.com",
            "mailgun.org", "amazonses.com");

    private static final Map<String, String> SOURCES = Map.ofEntries(
            Map.entry("linkedin.com", "LINKEDIN"), Map.entry("itpro.lk", "ITPRO"), Map.entry("topjobs.lk", "TOPJOBS"),
            Map.entry("rooster.jobs", "ROOSTER"), Map.entry("indeed.com", "INDEED"),
            Map.entry("myworkday.com", "WORKDAY"), Map.entry("myworkdayjobs.com", "WORKDAY"),
            Map.entry("workday.com", "WORKDAY"), Map.entry("greenhouse.io", "GREENHOUSE"),
            Map.entry("greenhouse-mail.io", "GREENHOUSE"), Map.entry("lever.co", "LEVER"));

    private CompanyNames() {
    }

    /**
     * "Ultra Aluminium (Pvt) Ltd" and "ultra aluminium" give the same key. Used for the
     * one-card-per-company rule, so a renamed card keeps working.
     */
    public static String key(String company) {
        String s = Normalizer.normalize(company, Normalizer.Form.NFKD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replace("&", " and ")
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .strip();
        List<String> words = new ArrayList<>(Arrays.asList(s.split(" ")));
        if (words.size() > 1 && words.getFirst().equals("the")) words.removeFirst();
        while (words.size() > 1 && LEGAL_SUFFIXES.contains(words.getLast())) words.removeLast();
        String key = String.join(" ", words).strip();
        if (key.isEmpty()) key = company.strip().toLowerCase(Locale.ROOT);
        return key.length() <= 200 ? key : key.substring(0, 200);
    }

    /**
     * Whether two keys can name the same company, for matching by email domain: "3cs" and
     * "3cs technologies" can; two client companies of one recruitment agency cannot.
     */
    public static boolean compatible(String keyA, String keyB) {
        return firstWord(keyA).equals(firstWord(keyB));
    }

    /** The company's own domain from a sender address, or empty for shared domains. */
    public static Optional<String> companyDomain(String emailAddress) {
        String domain = domainOf(emailAddress);
        if (domain == null || isShared(domain)) return Optional.empty();
        String[] labels = domain.split("\\.");
        int start = 0;
        while (labels.length - start > 2 && SENDING_SUBDOMAINS.contains(labels[start])) start++;
        return Optional.of(String.join(".", Arrays.copyOfRange(labels, start, labels.length)));
    }

    /** Where an application came from, judged by who sent the email. */
    public static String source(String emailAddress) {
        String domain = domainOf(emailAddress);
        if (domain == null) return "DIRECT";
        return SOURCES.entrySet().stream()
                .filter(e -> domain.equals(e.getKey()) || domain.endsWith("." + e.getKey()))
                .map(Map.Entry::getValue)
                .findFirst().orElse("DIRECT");
    }

    private static boolean isShared(String domain) {
        return SHARED_DOMAINS.stream().anyMatch(d -> domain.equals(d) || domain.endsWith("." + d));
    }

    private static String domainOf(String emailAddress) {
        if (emailAddress == null) return null;
        int at = emailAddress.lastIndexOf('@');
        if (at < 0 || at == emailAddress.length() - 1) return null;
        String domain = emailAddress.substring(at + 1).strip().toLowerCase(Locale.ROOT).replaceAll("[>.]+$", "");
        return domain.contains(".") ? domain : null;
    }

    private static String firstWord(String key) {
        int space = key.indexOf(' ');
        return space < 0 ? key : key.substring(0, space);
    }
}
