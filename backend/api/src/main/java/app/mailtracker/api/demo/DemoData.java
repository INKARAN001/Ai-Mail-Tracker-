package app.mailtracker.api.demo;

import app.mailtracker.common.domain.Deadline;
import app.mailtracker.common.domain.Stage;

import java.time.Duration;
import java.util.List;

/**
 * The sample inbox behind "Try the demo". Every company and address is made up; the
 * .example domain is reserved, so none of them can belong to anyone.
 */
final class DemoData {

    /** One sorted email. {@code ago} is how long before the demo starts it arrived. */
    record SampleEmail(String key, String fromEmail, String fromName, String subject, String snippet,
                       Duration ago, String category, int priority, String priorityReason,
                       boolean needsAction, String summary) {}

    /** One email on a card, and the stage it put the card in. */
    record Step(String emailKey, Stage stage) {}

    /** A deadline taken from one of the card's emails. {@code dueIn} counts from the demo's start. */
    record SampleDeadline(String emailKey, String title, Duration dueIn, Deadline.Kind kind) {}

    record SampleCard(String company, String domain, String role, String source, List<Step> steps,
                      SampleDeadline deadline) {}

    private static Duration days(int days, int hours) {
        return Duration.ofDays(days).plusHours(hours);
    }

    static final List<SampleEmail> EMAILS = List.of(
            new SampleEmail("northwind-applied", "careers@northwind.example", "Northwind Labs Careers",
                    "Thanks for applying: Software Engineer Intern",
                    "We have received your application and will review it shortly.",
                    days(16, 3), "APPLICATION", 3, "Application received; nothing to do yet.", false,
                    "Northwind Labs confirmed your Software Engineer Intern application."),
            new SampleEmail("bluefin-applied", "jobs@bluefin.example", "Bluefin Analytics",
                    "Application received: Data Analyst Trainee",
                    "Thank you for your interest in Bluefin Analytics.",
                    days(10, 5), "APPLICATION", 3, "Application received; nothing to do yet.", false,
                    "Bluefin Analytics received your Data Analyst Trainee application."),
            new SampleEmail("bluefin-test", "talent@bluefin.example", "Bluefin Talent Team",
                    "Next step: complete your online assessment",
                    "Please complete the 60-minute assessment before the deadline.",
                    days(1, 2), "APPLICATION", 5, "Online test due in two days.", true,
                    "Bluefin Analytics wants you to take a 60-minute online test within two days."),
            new SampleEmail("lakeview-applied", "hr@lakeview.example", "Lakeview Software HR",
                    "Your application for Associate QA Engineer",
                    "Thanks for applying to Lakeview Software.",
                    days(15, 1), "APPLICATION", 3, "Application received; nothing to do yet.", false,
                    "Lakeview Software received your Associate QA Engineer application."),
            new SampleEmail("lakeview-test", "hr@lakeview.example", "Lakeview Software HR",
                    "Lakeview Software: technical test",
                    "As the next step, please complete the technical test.",
                    days(9, 4), "APPLICATION", 4, "A technical test was requested.", false,
                    "Lakeview Software sent a technical test for the QA role."),
            new SampleEmail("lakeview-interview", "priya.n@lakeview.example", "Priya Nadarajah",
                    "Interview invitation: Associate QA Engineer",
                    "We would like to invite you to an interview on Monday at 10:00.",
                    days(0, 20), "APPLICATION", 5, "Interview to confirm.", true,
                    "Lakeview Software invited you to an interview on Monday at 10:00. Please confirm."),
            new SampleEmail("copperleaf-applied", "recruiting@copperleaf.example", "Copperleaf Systems",
                    "We received your application", "Thanks for applying for Junior Frontend Developer.",
                    days(20, 2), "APPLICATION", 3, "Application received; nothing to do yet.", false,
                    "Copperleaf Systems received your Junior Frontend Developer application."),
            new SampleEmail("copperleaf-rejected", "recruiting@copperleaf.example", "Copperleaf Systems",
                    "Update on your application",
                    "After careful consideration, we have decided to move forward with other candidates.",
                    days(5, 6), "APPLICATION", 2, "Rejection; no action needed.", false,
                    "Copperleaf Systems will not move forward with your application."),
            new SampleEmail("harbor-applied", "careers@harbor.example", "Harbor Fintech",
                    "Application received: Graduate Trainee", "Thank you for applying to Harbor Fintech.",
                    days(25, 3), "APPLICATION", 3, "Application received; nothing to do yet.", false,
                    "Harbor Fintech received your Graduate Trainee application."),
            new SampleEmail("harbor-interview", "careers@harbor.example", "Harbor Fintech",
                    "Interview schedule: Graduate Trainee",
                    "Your interview is confirmed for Thursday at 2:00 pm.",
                    days(14, 2), "APPLICATION", 4, "Interview scheduled.", false,
                    "Harbor Fintech confirmed your interview for Thursday at 2:00 pm."),
            new SampleEmail("harbor-offer", "dilan.p@harbor.example", "Dilan Perera",
                    "Offer letter: Graduate Trainee",
                    "We are delighted to offer you the position. Please reply by next week.",
                    days(2, 1), "APPLICATION", 5, "Offer to accept within a week.", true,
                    "Harbor Fintech offered you the Graduate Trainee role. Reply within a week."),
            new SampleEmail("kestrel-bounce", "mailer-daemon@googlemail.com", "Mail Delivery Subsystem",
                    "Delivery Status Notification (Failure)",
                    "Your message wasn't delivered to hr@kestrel.example because the address couldn't be found.",
                    days(4, 0), "BOUNCE", 4, "An application email did not arrive.", true,
                    "Your email to hr@kestrel.example bounced; check the address and send it again."),
            new SampleEmail("alert", "alerts@jobs.example", "Job alerts",
                    "12 new Software Engineer jobs in Colombo", "New jobs matching your search.",
                    days(0, 6), "JOB_ALERT", 2, "Job alert; look when you have time.", false,
                    "12 new Software Engineer jobs in Colombo."),
            new SampleEmail("lecturer", "registrar@university.example", "Faculty Office",
                    "Final year project: submission date moved",
                    "The final year project submission date has moved to the 15th.",
                    days(3, 3), "PERSON", 4, "A university deadline changed.", true,
                    "Your final year project is now due on the 15th."),
            new SampleEmail("code", "no-reply@bank.example", "Example Bank",
                    "Your sign-in code is 482913", "Use this code to sign in. It expires in 10 minutes.",
                    days(0, 3), "CODE_SECURITY", 1, "Sign-in code; it has expired.", false,
                    "A sign-in code from Example Bank."),
            new SampleEmail("order", "orders@shop.example", "Example Shop",
                    "Your order has shipped", "Your order #20431 is on its way.",
                    days(6, 2), "ORDER", 2, "Shipping update.", false,
                    "Your order #20431 has shipped."),
            new SampleEmail("promo", "news@courses.example", "Example Courses",
                    "50% off all cloud courses this week", "Limited time offer on every cloud course.",
                    days(7, 4), "PROMOTION", 1, "Promotion.", false,
                    "A discount on online cloud courses."));

    static final List<SampleCard> CARDS = List.of(
            new SampleCard("Northwind Labs", "northwind.example", "Software Engineer Intern", "DIRECT",
                    List.of(new Step("northwind-applied", Stage.APPLIED)), null),
            new SampleCard("Bluefin Analytics", "bluefin.example", "Data Analyst Trainee", "DIRECT",
                    List.of(new Step("bluefin-applied", Stage.APPLIED), new Step("bluefin-test", Stage.ASSESSMENT)),
                    new SampleDeadline("bluefin-test", "Bluefin online assessment", Duration.ofDays(2),
                            Deadline.Kind.TEST)),
            new SampleCard("Lakeview Software", "lakeview.example", "Associate QA Engineer", "DIRECT",
                    List.of(new Step("lakeview-applied", Stage.APPLIED), new Step("lakeview-test", Stage.ASSESSMENT),
                            new Step("lakeview-interview", Stage.INTERVIEW)),
                    new SampleDeadline("lakeview-interview", "Lakeview interview", Duration.ofDays(4),
                            Deadline.Kind.INTERVIEW)),
            new SampleCard("Copperleaf Systems", "copperleaf.example", "Junior Frontend Developer", "DIRECT",
                    List.of(new Step("copperleaf-applied", Stage.APPLIED),
                            new Step("copperleaf-rejected", Stage.REJECTED)), null),
            new SampleCard("Harbor Fintech", "harbor.example", "Graduate Trainee", "DIRECT",
                    List.of(new Step("harbor-applied", Stage.APPLIED), new Step("harbor-interview", Stage.INTERVIEW),
                            new Step("harbor-offer", Stage.OFFER)),
                    new SampleDeadline("harbor-offer", "Reply to the Harbor Fintech offer", Duration.ofDays(6),
                            Deadline.Kind.FORM)),
            new SampleCard("kestrel.example", "kestrel.example", null, "DIRECT",
                    List.of(new Step("kestrel-bounce", Stage.NOT_DELIVERED)), null));

    private DemoData() {
    }
}
