package com.aquagrow.mcp.client;

import com.aquagrow.mcp.client.FeedAccessOverview.Access;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FeedAccessOverviewTest {

    @Test
    void anEndedAccessCanFeedWhileTheWarehouseStillTakesEntries() {
        assertThat(access("APPROVED", true, false, true).canFeed()).isTrue();
        assertThat(access("APPROVED", true, false, false).canFeed()).isFalse();
    }

    @Test
    void withoutAWordFromTheApiAnEndedAccessCannotFeed() {
        assertThat(access("APPROVED", true, false, null).canFeed()).isFalse();
        assertThat(access("APPROVED", false, false, null).canFeed()).isTrue();
    }

    @Test
    void onlyAnApprovedAccessThatIsNotClosingCanFeed() {
        assertThat(access("APPROVED", false, true, true).canFeed()).isFalse();
        assertThat(access("REVOKED", false, false, true).canFeed()).isFalse();
    }

    private static Access access(String status, boolean expired, boolean closing, Boolean drawable) {
        return new Access("b1", List.of("Grower"), status, expired, closing, drawable);
    }
}
