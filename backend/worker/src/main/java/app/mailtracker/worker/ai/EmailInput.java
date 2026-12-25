package app.mailtracker.worker.ai;

import java.time.ZonedDateTime;

/**
 * What the classifier sees: sender, subject, when it arrived (in the user's time zone, so the
 * model can resolve "next Friday"), and the cleaned text, already cut to the size limit.
 */
public record EmailInput(String fromEmail, String fromName, String subject, ZonedDateTime receivedAt, String text) {}
