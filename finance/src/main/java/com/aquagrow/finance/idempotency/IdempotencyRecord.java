package com.aquagrow.finance.idempotency;

import com.aquagrow.finance.security.TenantGuardListener;
import com.aquagrow.finance.security.TenantOwned;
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
 * An idempotency key a farm has used, with the response its request got.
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

    /** The operation the key was used for, such as {@code expenses.enter}. */
    @Column(nullable = false, length = 100)
    private String operation;

    /** SHA-256 of the request, in hex. */
    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    /** The response as JSON; none until the request has run. */
    @Column(columnDefinition = "text")
    private String response;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
