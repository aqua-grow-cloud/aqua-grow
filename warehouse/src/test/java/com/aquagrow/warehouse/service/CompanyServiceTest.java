package com.aquagrow.warehouse.service;

import com.aquagrow.warehouse.exception.BusinessException;
import com.aquagrow.warehouse.model.Company;
import com.aquagrow.warehouse.model.CompanyStatus;
import com.aquagrow.warehouse.security.Caller;
import com.aquagrow.warehouse.security.CallerContext;
import com.aquagrow.warehouse.security.OperatorScope;
import com.aquagrow.warehouse.security.TenantIsolationException;
import com.aquagrow.warehouse.support.PostgresTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@PostgresTest
@Import(CompanyService.class)
class CompanyServiceTest {

    @Autowired CompanyService service;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void emptyTheTable() {
        jdbc.update("delete from warehouse.companies");
        signInAsOperator();
    }

    @AfterEach
    void signOut() {
        CallerContext.clear();
    }

    private static void signInAsOperator() {
        CallerContext.set(new Caller("operator", "operator", "Warehouse", true, false));
    }

    private static void signInAs(String accountId, String companyId) {
        CallerContext.set(new Caller(accountId, companyId, "Farm", false, false));
    }

    private static <T> T asOperator(Supplier<T> work) {
        return OperatorScope.call(work);
    }

    private Company enrol(String companyId) {
        return asOperator(() -> service.enrol(companyId, "Farm " + companyId));
    }

    private String storedStatus(String companyId) {
        return jdbc.queryForObject("select status from warehouse.companies where tenant_id = ?", String.class,
                companyId);
    }

    @Test
    void enrollingStoresTheCompanyAsItsOwnOwner() {
        Company company = enrol(" c1 ");

        assertThat(company.getTenantId()).isEqualTo("c1");
        assertThat(company.getStatus()).isEqualTo(CompanyStatus.ENROLLED);
        assertThat(storedStatus("c1")).isEqualTo("ENROLLED");
    }

    @Test
    void enrollingTwiceThrowsAndLeavesTheCompanyAlone() {
        enrol("c1");
        asOperator(() -> service.switchOn("c1"));

        assertThatThrownBy(() -> enrol("c1")).isInstanceOf(BusinessException.class)
                .hasMessageContaining("already enrolled");
        assertThat(storedStatus("c1")).isEqualTo("ACTIVE");
    }

    @Test
    void aCompanyIsSwitchedOnSuspendedAndSwitchedOnAgain() {
        enrol("c1");

        assertThat(asOperator(() -> service.switchOn("c1")).getStatus()).isEqualTo(CompanyStatus.ACTIVE);
        assertThat(storedStatus("c1")).isEqualTo("ACTIVE");
        assertThat(asOperator(() -> service.suspend("c1")).getStatus()).isEqualTo(CompanyStatus.SUSPENDED);
        assertThat(storedStatus("c1")).isEqualTo("SUSPENDED");
        assertThat(asOperator(() -> service.switchOn("c1")).getStatus()).isEqualTo(CompanyStatus.ACTIVE);
    }

    @Test
    void anUnknownCompanyCannotBeSwitchedOnOrSuspended() {
        assertThatThrownBy(() -> asOperator(() -> service.switchOn("nobody"))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> asOperator(() -> service.suspend("nobody"))).isInstanceOf(BusinessException.class);
    }

    @Test
    void anEnrolledOrActiveCompanyIsAccepted() {
        enrol("c1");

        signInAs("c1", "c1");
        assertThat(service.requireEnrolled().getStatus()).isEqualTo(CompanyStatus.ENROLLED);

        signInAsOperator();
        asOperator(() -> service.switchOn("c1"));
        signInAs("c1", "c1");
        assertThat(service.requireEnrolled().getStatus()).isEqualTo(CompanyStatus.ACTIVE);
    }

    @Test
    void aBranchIsAcceptedThroughItsParentCompany() {
        enrol("c1");
        signInAs("branch-1", "c1");

        assertThat(service.requireEnrolled().getTenantId()).isEqualTo("c1");
    }

    @Test
    void anUnknownCompanyIsNotAccepted() {
        enrol("c1");
        signInAs("c2", "c2");

        assertThatThrownBy(service::requireEnrolled).isInstanceOf(BusinessException.class);
    }

    @Test
    void aSuspendedCompanyIsNotAccepted() {
        enrol("c1");
        asOperator(() -> service.suspend("c1"));
        signInAs("c1", "c1");

        assertThatThrownBy(service::requireEnrolled).isInstanceOf(BusinessException.class)
                .hasMessageContaining("suspended");
    }

    @Test
    void theSystemLoginHasNoCompanyToAccept() {
        CallerContext.set(new Caller(null, null, null, false, true));

        assertThatThrownBy(service::requireEnrolled).isInstanceOf(BusinessException.class);
    }

    @Test
    void outsideOperatorScopeNobodyChangesAnotherCompany() {
        enrol("c1");
        signInAs("c2", "c2");

        assertThatThrownBy(() -> service.switchOn("c1")).isInstanceOf(TenantIsolationException.class);
        assertThat(storedStatus("c1")).isEqualTo("ENROLLED");
    }

    @Test
    void enrollingASuspendedCompanyAgainReturnsItToEnrolledUnderItsNewName() {
        enrol("c1");
        asOperator(() -> service.suspend("c1"));

        Company company = asOperator(() -> service.enrol(" c1 ", " New Name "));

        assertThat(company.getStatus()).isEqualTo(CompanyStatus.ENROLLED);
        assertThat(storedStatus("c1")).isEqualTo("ENROLLED");
        assertThat(jdbc.queryForObject("select name from warehouse.companies where tenant_id = 'c1'", String.class))
                .isEqualTo("New Name");
    }
}
