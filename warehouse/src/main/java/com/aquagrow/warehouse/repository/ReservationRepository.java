package com.aquagrow.warehouse.repository;

import com.aquagrow.warehouse.model.Reservation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Optional;

public interface ReservationRepository extends JpaRepository<Reservation, String> {

    Optional<Reservation> findByTenantIdAndStockItemId(String tenantId, String stockItemId);

    /** Every company's reservations of an item: called inside {@code OperatorScope}, so that none is filtered out. */
    @Query("select coalesce(sum(r.reservedKg), 0) from Reservation r where r.stockItemId = :itemId")
    BigDecimal totalReserved(@Param("itemId") String stockItemId);

    @Query("select coalesce(sum(r.reservedKg), 0) from Reservation r "
            + "where r.stockItemId = :itemId and r.tenantId = :companyId")
    BigDecimal reservedFor(@Param("companyId") String companyId, @Param("itemId") String stockItemId);

    @Query("select coalesce(sum(r.reservedKg), 0) from Reservation r "
            + "where r.stockItemId = :itemId and r.tenantId <> :companyId")
    BigDecimal reservedForOthers(@Param("companyId") String companyId, @Param("itemId") String stockItemId);
}
