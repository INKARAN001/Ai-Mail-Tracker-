package app.mailtracker.worker.board;

import app.mailtracker.common.domain.Stage;

import java.util.List;
import java.util.Optional;

/**
 * The plan's rule for cards: a new email only moves a card forward, or to REJECTED; the user
 * can move it anywhere. Emails older than the card's latest activity are history and never
 * move it, because emails are not always read in the order they arrived.
 */
public final class StageRules {

    private static final List<Stage> PROGRESS =
            List.of(Stage.NOT_DELIVERED, Stage.APPLIED, Stage.ASSESSMENT, Stage.INTERVIEW, Stage.OFFER);

    private StageRules() {
    }

    /** The stage to move the card to, or empty to leave it where it is. */
    public static Optional<Stage> next(Stage current, Stage said, boolean newerThanCard) {
        if (!newerThanCard || said == current || current == Stage.WITHDRAWN) {
            return Optional.empty(); // a withdrawn card is the user's own decision
        }
        if (said == Stage.REJECTED || said == Stage.WITHDRAWN) {
            return Optional.of(said);
        }
        if (said == Stage.NOT_DELIVERED) {
            return Optional.empty(); // a bounce never undoes progress made another way
        }
        if (current == Stage.REJECTED) {
            // Only clear new progress reopens a closed card, for example an interview for another role.
            return rank(said) >= rank(Stage.ASSESSMENT) ? Optional.of(said) : Optional.empty();
        }
        return rank(said) > rank(current) ? Optional.of(said) : Optional.empty();
    }

    private static int rank(Stage stage) {
        return PROGRESS.indexOf(stage);
    }
}
