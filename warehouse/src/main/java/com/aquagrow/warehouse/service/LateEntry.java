package com.aquagrow.warehouse.service;

import com.aquagrow.warehouse.model.AccessStatus;
import com.aquagrow.warehouse.model.FeedAccess;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/**
 * For how long after an access ends feeding from within its dates can still be entered. Only approved access takes
 * late entries: one that was revoked or closed stops at once.
 */
@Component
public class LateEntry {

    private final int days;

    public LateEntry(@Value("${warehouse.late-entry-days:3}") int days) {
        if (days < 0) {
            throw new IllegalArgumentException("warehouse.late-entry-days must not be negative");
        }
        this.days = days;
    }

    /** The last day on which feeding can be entered, or null before approval. */
    public LocalDate lastDay(FeedAccess access) {
        return access.getValidTo() == null ? null : access.getValidTo().plusDays(days);
    }

    /** Approved, and not past the last day for entering feeding. */
    public boolean isDrawable(FeedAccess access, LocalDate today) {
        LocalDate lastDay = lastDay(access);
        return access.getStatus() == AccessStatus.APPROVED && lastDay != null && !today.isAfter(lastDay);
    }
}
