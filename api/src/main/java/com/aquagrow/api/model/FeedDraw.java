package com.aquagrow.api.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.time.Instant;

/**
 * One change of feed logs made through the warehouse, under its Idempotency-Key: a feeding or a bulk entry drawn,
 * or a feed log edited or deleted.
 * <p>
 * A draw is committed as {@link DrawState#PENDING} before the warehouse is asked, under api's own warehouse key and
 * with the exact bytes sent. Its logs are saved, and it is marked {@link DrawState#DONE}, in a second transaction
 * that finds it still pending. One that stays pending is undone at the warehouse by {@code FeedDrawRecovery}
 * and marked {@link DrawState#UNDONE}. An edit or delete that gives feed back is finished by its
 * {@link FeedReturn}s instead.
 */
@Entity
@EntityListeners(com.aquagrow.api.security.TenantGuardListener.class)
@Table(name = "feed_draws")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@org.hibernate.annotations.Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
public class FeedDraw implements com.aquagrow.api.security.TenantOwned {

    public enum DrawState { PENDING, DONE, UNDONE }

    /** GIVE_BACK: feed a log owes the warehouse, sent back on its own so its refusal never undoes the user's change. */
    public enum Operation { CREATE, BULK, UPDATE, DELETE, GIVE_BACK }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    /** The account that logs the feed: it draws as itself, never as its parent. */
    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    /** The parent farm, or the account itself: the warehouse's customer. */
    @Column(name = "company_id", nullable = false)
    private String companyId;

    @Column(name = "idem_key", nullable = false)
    private String idemKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "operation", nullable = false, length = 16)
    private Operation operation;

    /** What api was asked, as JSON: tells a repeat from another request, and finishes an edit later. */
    @JsonIgnore
    @Column(name = "request", nullable = false, columnDefinition = "text")
    private String request;

    /** The feed log an edit or delete is for. */
    @Column(name = "feed_log_id")
    private String feedLogId;

    /** The draw's own Idempotency-Key at the warehouse, unique to this account's draw. */
    @Column(name = "warehouse_key", length = 36)
    private String warehouseKey;

    /** The exact bytes sent under {@link #warehouseKey}: every resend sends them again. */
    @JsonIgnore
    @ToString.Exclude
    @Column(name = "draw_body", columnDefinition = "text")
    private String drawBody;

    /** How many times the draw was sent. A refusal of the only send needs no cancel. */
    @Column(name = "sends", nullable = false)
    private int sends;

    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false, length = 16)
    private DrawState state;

    /** The feed logs made or changed, comma separated, for a repeat of the request. */
    @Column(name = "result_log_ids", columnDefinition = "text")
    private String resultLogIds;

    /** Why it was undone, for a repeat of the request. */
    @Column(name = "message", columnDefinition = "text")
    private String message;

    /** Set once api decided to cancel the draw at the warehouse: from then on its logs are never saved. */
    @Column(name = "cancel_requested_at")
    private Instant cancelRequestedAt;

    /** Why recovery could not finish it yet. Set means it is still retried and should be looked at. */
    @Column(name = "recovery_error", columnDefinition = "text")
    private String recoveryError;

    @Column(name = "recovery_attempts", nullable = false)
    private int recoveryAttempts;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "finished_at")
    private Instant finishedAt;
}
