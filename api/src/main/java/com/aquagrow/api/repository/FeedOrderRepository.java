package com.aquagrow.api.repository;

import com.aquagrow.api.model.FeedOrder;
import com.aquagrow.api.model.OrderStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface FeedOrderRepository extends JpaRepository<FeedOrder, String> {
    List<FeedOrder> findByTenantId(String tenantId);

    List<FeedOrder> findByTenantIdAndStatus(String tenantId, OrderStatus status);

    List<FeedOrder> findByTenantIdOrderByOrderDateDesc(String tenantId);

    /**
     * Marks an order as received unless it already is. Of several receipts running at once, only one gets 1 back.
     * A bulk update skips the tenant guard, so the caller must have loaded the order first.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE FeedOrder o SET o.status = com.aquagrow.api.model.OrderStatus.RECEIVED, o.receivedDate = :now " +
           "WHERE o.id = :id AND o.status <> com.aquagrow.api.model.OrderStatus.RECEIVED")
    int markReceived(@Param("id") String id, @Param("now") LocalDateTime now);
}
