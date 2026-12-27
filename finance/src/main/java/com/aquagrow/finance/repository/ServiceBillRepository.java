package com.aquagrow.finance.repository;

import com.aquagrow.finance.model.ServiceBill;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ServiceBillRepository extends JpaRepository<ServiceBill, String> {

    /** Holds the bill until the transaction ends, so that its changes happen one at a time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from ServiceBill b where b.id = :id")
    Optional<ServiceBill> lock(String id);

    @Query("select b from ServiceBill b order by b.month desc, b.createdAt desc, b.id")
    List<ServiceBill> latestFirst();
}
