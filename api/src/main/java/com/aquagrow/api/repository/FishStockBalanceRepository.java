package com.aquagrow.api.repository;

import com.aquagrow.api.model.FishStockBalance;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Repository
public interface FishStockBalanceRepository extends JpaRepository<FishStockBalance, String> {

    Optional<FishStockBalance> findByTenantIdAndPondIdAndFishTypeId(
            String tenantId, String pondId, String fishTypeId);

    java.util.List<FishStockBalance> findByTenantIdAndPondId(String tenantId, String pondId);

    /**
     * Atomically decrements the balance only if enough is available.
     * Returns the number of rows updated: 1 on success, 0 if the balance
     * was insufficient (or the row doesn't exist) — mirrors
     * {@code FeedStockRepository.deductStock}.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Transactional
    @Query("UPDATE FishStockBalance b SET b.balance = b.balance - :amount " +
           "WHERE b.tenantId = :tenantId AND b.pondId = :pondId AND b.fishTypeId = :fishTypeId " +
           "AND b.balance >= :amount")
    int deductBalance(
            @Param("tenantId") String tenantId,
            @Param("pondId") String pondId,
            @Param("fishTypeId") String fishTypeId,
            @Param("amount") int amount
    );

    /**
     * Atomically adds a signed delta to an existing balance row, never taking it below zero.
     * Returns the number of rows updated: 0 means there is no row for this
     * pond/fish-type/tenant, or a negative delta is larger than the balance.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Transactional
    @Query("UPDATE FishStockBalance b SET b.balance = b.balance + :delta " +
           "WHERE b.tenantId = :tenantId AND b.pondId = :pondId AND b.fishTypeId = :fishTypeId " +
           "AND b.balance + :delta >= 0")
    int incrementBalance(
            @Param("tenantId") String tenantId,
            @Param("pondId") String pondId,
            @Param("fishTypeId") String fishTypeId,
            @Param("delta") int delta
    );

    /**
     * Adds to the balance, creating the row if there is none. One statement, so two first stockings
     * of the same pond and fish type cannot collide. {@code delta} must be positive.
     * Native, so the tenant filter does not apply: the tenant is part of the values and the conflict key.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Transactional
    @Query(value = "INSERT INTO fish_stock_balances (id, pond_id, fish_type_id, tenant_id, balance) " +
           "VALUES (:id, :pondId, :fishTypeId, :tenantId, :delta) " +
           "ON CONFLICT (pond_id, fish_type_id, tenant_id) " +
           "DO UPDATE SET balance = fish_stock_balances.balance + excluded.balance", nativeQuery = true)
    int upsertBalance(
            @Param("id") String id,
            @Param("tenantId") String tenantId,
            @Param("pondId") String pondId,
            @Param("fishTypeId") String fishTypeId,
            @Param("delta") int delta
    );
}
