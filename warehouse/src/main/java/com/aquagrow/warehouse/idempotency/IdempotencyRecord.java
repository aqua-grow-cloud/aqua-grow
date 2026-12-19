package com.aquagrow.warehouse.idempotency;

import com.aquagrow.warehouse.security.TenantGuardListener;
import com.aquagrow.warehouse.security.TenantOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Filter;

import java.time.Instant;

/**
 * An idempotency key a company has used, with the response its request got. Owned by the company that sent it;
 * the operator's own requests are kept under the operator's tenant.
 *
 * Rows are created by {@link IdempotencyService} with an {@code INSERT ... ON CONFLICT DO NOTHING}, never by
 * persisting this entity.
 */
@Entity
@Table(name = "idempotency_keys")
@Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
@EntityListeners(TenantGuardListener.class)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IdempotencyRecord implements TenantOwned {

    @Id
    private String id;

    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    @Column(name = "idem_key", nullable = false)
    private String idemKey;

    /** The operation the key was used or cancelled for, such as {@code orders.receive}. */
    @Column(nullable = false, length = 100)
    private String operation;

    /** SHA-256 of the request, in hex; none on a key cancelled before it was used. */
    @Column(name = "request_hash", length = 64)
    private String requestHash;

    /** The response as JSON; none until the request has run, and none on a key cancelled before it was used. */
    @Column(columnDefinition = "text")
    private String response;

    /** Cancelled: the key refuses every request from now on. */
    @Column(nullable = false)
    private boolean burned;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
