package com.aquagrow.finance.repository;

import com.aquagrow.finance.model.LeasePond;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface LeasePondRepository extends JpaRepository<LeasePond, String> {

    List<LeasePond> findByLeaseIdInOrderByPondNameAscIdAsc(Collection<String> leaseIds);
}
