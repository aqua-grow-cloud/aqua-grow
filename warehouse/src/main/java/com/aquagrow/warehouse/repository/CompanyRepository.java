package com.aquagrow.warehouse.repository;

import com.aquagrow.warehouse.model.Company;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CompanyRepository extends JpaRepository<Company, String> {

    /**
     * Records that a company asks to enrol: a new record, or a rejected one reopened. Any other record is left as
     * it is. One statement, so that two users of a company asking at once cannot collide.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "INSERT INTO warehouse.companies (tenant_id, name, status, version) "
            + "VALUES (:companyId, :name, 'REQUESTED', 0) "
            + "ON CONFLICT (tenant_id) DO UPDATE SET name = excluded.name, status = excluded.status, "
            + "version = companies.version + 1 WHERE companies.status = 'REJECTED'", nativeQuery = true)
    void recordRequest(@Param("companyId") String companyId, @Param("name") String name);
}
