package com.aquagrow.api.warehouse;

import com.aquagrow.api.service.FeedAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Closes at the warehouse the access of every batch that has finished, retrying each run until the warehouse
 * confirms. Does nothing when the warehouse is not in use.
 */
@Component
@RequiredArgsConstructor
public class FeedAccessCloseJob {

    private final FeedAccessService feedAccessService;

    @Scheduled(initialDelayString = "${warehouse.close-retry-delay:PT1M}",
            fixedDelayString = "${warehouse.close-retry-delay:PT1M}")
    public void closeFinishedBatches() {
        feedAccessService.closeMarked();
    }
}
