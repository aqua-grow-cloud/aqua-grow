package com.aquagrow.finance.repository;

import com.aquagrow.finance.model.LeaseInstalment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface LeaseInstalmentRepository extends JpaRepository<LeaseInstalment, String> {

    List<LeaseInstalment> findByLeaseIdIn(Collection<String> leaseIds);
}
