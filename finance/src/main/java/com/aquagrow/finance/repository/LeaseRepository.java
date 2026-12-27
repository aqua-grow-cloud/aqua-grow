package com.aquagrow.finance.repository;

import com.aquagrow.finance.model.Lease;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface LeaseRepository extends JpaRepository<Lease, String> {

    /** Holds the lease until the transaction ends, so that its changes happen one at a time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from Lease l where l.id = :id")
    Optional<Lease> lock(String id);

    List<Lease> findAllByOrderByStartDateDescCreatedAtDescIdDesc();

    /** Leases that run on any day of the period. */
    @Query("select l from Lease l where l.startDate <= :end and coalesce(l.endedOn, l.endDate) >= :start")
    List<Lease> running(LocalDate start, LocalDate end);
}
