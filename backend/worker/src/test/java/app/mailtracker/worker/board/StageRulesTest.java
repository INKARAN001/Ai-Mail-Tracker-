package app.mailtracker.worker.board;

import org.junit.jupiter.api.Test;

import static app.mailtracker.common.domain.Stage.APPLIED;
import static app.mailtracker.common.domain.Stage.ASSESSMENT;
import static app.mailtracker.common.domain.Stage.INTERVIEW;
import static app.mailtracker.common.domain.Stage.NOT_DELIVERED;
import static app.mailtracker.common.domain.Stage.OFFER;
import static app.mailtracker.common.domain.Stage.REJECTED;
import static app.mailtracker.common.domain.Stage.WITHDRAWN;
import static org.assertj.core.api.Assertions.assertThat;

class StageRulesTest {

    @Test
    void newerEmailsMoveCardsForwardOnly() {
        assertThat(StageRules.next(APPLIED, INTERVIEW, true)).contains(INTERVIEW);
        assertThat(StageRules.next(ASSESSMENT, OFFER, true)).contains(OFFER);
        assertThat(StageRules.next(INTERVIEW, APPLIED, true)).isEmpty();
        assertThat(StageRules.next(INTERVIEW, INTERVIEW, true)).isEmpty();
    }

    @Test
    void rejectionAlwaysApplies() {
        assertThat(StageRules.next(APPLIED, REJECTED, true)).contains(REJECTED);
        assertThat(StageRules.next(OFFER, REJECTED, true)).contains(REJECTED);
    }

    @Test
    void olderEmailsAreHistoryAndNeverMoveTheCard() {
        assertThat(StageRules.next(REJECTED, INTERVIEW, false)).isEmpty();
        assertThat(StageRules.next(INTERVIEW, REJECTED, false)).isEmpty();
    }

    @Test
    void onlyClearProgressReopensARejectedCard() {
        assertThat(StageRules.next(REJECTED, INTERVIEW, true)).contains(INTERVIEW);
        assertThat(StageRules.next(REJECTED, APPLIED, true)).isEmpty();
    }

    @Test
    void aBounceNeverUndoesProgressButAResendCanMoveOn() {
        assertThat(StageRules.next(APPLIED, NOT_DELIVERED, true)).isEmpty();
        assertThat(StageRules.next(NOT_DELIVERED, APPLIED, true)).contains(APPLIED);
    }

    @Test
    void aWithdrawnCardIsTheUsersDecision() {
        assertThat(StageRules.next(WITHDRAWN, OFFER, true)).isEmpty();
        assertThat(StageRules.next(WITHDRAWN, REJECTED, true)).isEmpty();
    }
}
