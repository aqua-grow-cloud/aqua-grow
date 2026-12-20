package com.aquagrow.api.model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * A warehouse issue behind a feed log, and what of it the log still holds. A log can have several; one with none
 * was logged from the farm's own stock and moves no warehouse stock.
 */
@Entity
@EntityListeners(com.aquagrow.api.security.TenantGuardListener.class)
@Table(name = "feed_log_issues")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@org.hibernate.annotations.Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
public class FeedLogIssue implements com.aquagrow.api.security.TenantOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    @Column(name = "feed_log_id", nullable = false)
    private String feedLogId;

    @Column(name = "issue_id", nullable = false)
    private String issueId;

    /** The access it was drawn under: only issues of the same access can be replaced by a draw. */
    @Column(name = "access_id", nullable = false)
    private String accessId;

    @Column(name = "kg", nullable = false, precision = 14, scale = 3)
    private BigDecimal kg;

    /**
     * Owed back to the warehouse: an issue of an older access that an edit drew anew, whose return the warehouse
     * refused. It is not counted in the log's amount and is given back with the log's next change or delete.
     */
    @Column(name = "give_back", nullable = false)
    private boolean giveBack;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
