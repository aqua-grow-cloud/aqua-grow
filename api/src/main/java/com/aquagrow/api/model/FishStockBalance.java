package com.aquagrow.api.model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Live running balance of available fish per pond/fish-type/tenant.
 * Derived/cached from {@link FishStockEvent} history (the event ledger
 * remains authoritative); this table exists so "what's available right
 * now" is an O(1) read and an atomic conditional-update guard, the same
 * pattern already used by {@link FeedStock#getCurrentStock()}.
 */
@Entity
@EntityListeners(com.aquagrow.api.security.TenantGuardListener.class)
@Table(name = "fish_stock_balances")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@org.hibernate.annotations.Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
public class FishStockBalance implements com.aquagrow.api.security.TenantOwned {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(name = "pond_id", nullable = false)
    private String pondId;

    @Column(name = "fish_type_id", nullable = false)
    private String fishTypeId;

    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    @Column(nullable = false)
    @Builder.Default
    private Integer balance = 0;
}
