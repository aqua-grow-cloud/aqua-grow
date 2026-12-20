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
 * One request of a batch for warehouse feed, as the api made it. The warehouse keeps the request itself; this keeps
 * what only the api may hold: the exact bytes sent under the request's Idempotency-Key, and the feed token.
 * <p>
 * The token is server-side only. It is never serialized, logged or returned to a browser.
 */
@Entity
@EntityListeners(com.aquagrow.api.security.TenantGuardListener.class)
@Table(name = "feed_access_links")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@org.hibernate.annotations.Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
public class FeedAccessLink implements com.aquagrow.api.security.TenantOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    /** The account (farm) whose batch asked. */
    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    /** The parent farm, or the account itself when it has none: the warehouse's customer. */
    @Column(name = "company_id", nullable = false)
    private String companyId;

    @Column(name = "batch_id", nullable = false)
    private String batchId;

    @Column(name = "request_key", nullable = false)
    private String requestKey;

    @JsonIgnore
    @ToString.Exclude
    @Column(name = "request_body", nullable = false, columnDefinition = "text")
    private String requestBody;

    /** The warehouse's id for the request, once it has answered. */
    @Column(name = "access_id")
    private String accessId;

    @JsonIgnore
    @ToString.Exclude
    @Column(name = "feed_token", length = 512)
    private String feedToken;

    @JsonIgnore
    @ToString.Exclude
    @Column(name = "token_claim", length = 36)
    private String tokenClaim;

    @JsonIgnore
    @Column(name = "token_claimed_until")
    private Instant tokenClaimedUntil;

    /** Every seed of the batch is finished, so the access is to be closed at the warehouse. */
    @Column(name = "close_requested_at")
    private Instant closeRequestedAt;

    /** The warehouse confirmed the access closed. */
    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
