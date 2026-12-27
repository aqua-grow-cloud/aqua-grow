package com.aquagrow.finance.repository;

import com.aquagrow.finance.model.ServiceCompany;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ServiceCompanyRepository extends JpaRepository<ServiceCompany, String> {

    List<ServiceCompany> findAllByOrderByNameAscIdAsc();

    Optional<ServiceCompany> findFirstByNameIgnoreCase(String name);
}
