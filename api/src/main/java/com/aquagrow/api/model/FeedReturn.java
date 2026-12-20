package com.aquagrow.api.model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Feed given back from one issue of a feed log, recorded before it is sent. It is finished by sending it again
 * under the same key with the same kg, by the user or by {@code FeedDrawRecovery}, until the warehouse answers.
 * A refusal is kept as {@link ReturnState#REFUSED} and the feed log is left as it was.
 */
@Entity
@EntityListeners(com.aquagrow.api.security.TenantGuardListener.class)
@Table(name = "feed_returns")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@org.hibernate.annotations.Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
public class FeedReturn implements com.aquagrow.api.security.TenantOwned {

    /** CANCELLED: never sent, because another return of its change was refused. */
    public enum ReturnState { PENDING, DONE, REFUSED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    @Column(name = "company_id", nullable = false)
    private String companyId;

    /** The {@link FeedDraw} (edit or delete) this return is part of. */
    @Column(name = "draw_id", nullable = false, length = 36)
    private String drawId;

    @Column(name = "feed_log_id", nullable = false)
    private String feedLogId;

    @Column(name = "issue_id", nullable = false)
    private String issueId;

    @Column(name = "return_key", nullable = false, unique = true, length = 36)
    private String returnKey;

    @Column(name = "kg", nullable = false, precision = 14, scale = 3)
    private BigDecimal kg;

    /** Taken from an issue the log no longer counted in its amount: finishing it does not lower the log. */
    @Column(name = "from_owed", nullable = false)
    private boolean fromOwed;

    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false, length = 16)
    private ReturnState state;

    /** When it was first sent. One that was sent is always finished, even if its change was refused meanwhile. */
    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "message", columnDefinition = "text")
    private String message;

    @Column(name = "recovery_error", columnDefinition = "text")
    private String recoveryError;

    @Column(name = "recovery_attempts", nullable = false)
    private int recoveryAttempts;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "finished_at")
    private Instant finishedAt;
}
