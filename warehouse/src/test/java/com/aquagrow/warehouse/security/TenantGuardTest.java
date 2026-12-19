package com.aquagrow.warehouse.security;

import com.aquagrow.warehouse.security.TenantIsolationException.Kind;
import lombok.AllArgsConstructor;
import lombok.Data;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TenantGuardTest {

    @Data
    @AllArgsConstructor
    static class Owned implements TenantOwned {
        private String tenantId;
    }

    private static Owned recordOf(String tenant) {
        return new Owned(tenant);
    }

    private static Caller companyUser(String company) {
        return new Caller(company, company, "Farm " + company, false, false);
    }

    @BeforeEach
    void signIn() {
        CallerContext.set(companyUser("c1"));
    }

    @AfterEach
    void signOut() {
        CallerContext.clear();
    }

    @Test
    void theOwnerIsUnaffected() {
        TenantGuard.checkLoad(recordOf("c1"));
        TenantGuard.checkPersist(recordOf("c1"));
        TenantGuard.checkWrite(recordOf("c1"), "update");
    }

    @Test
    void anotherCompanysRecordIsNotFound() {
        assertThatThrownBy(() -> TenantGuard.checkLoad(recordOf("c2")))
                .isInstanceOfSatisfying(TenantIsolationException.class,
                        e -> assertThat(e.getKind()).isEqualTo(Kind.NOT_FOUND));
    }

    @Test
    void anotherCompanysRecordCannotBeCreatedChangedOrDeleted() {
        assertThatThrownBy(() -> TenantGuard.checkPersist(recordOf("c2")))
                .isInstanceOf(TenantIsolationException.class);
        assertThatThrownBy(() -> TenantGuard.checkWrite(recordOf("c2"), "update"))
                .isInstanceOf(TenantIsolationException.class);
        assertThatThrownBy(() -> TenantGuard.checkWrite(recordOf("c2"), "delete"))
                .isInstanceOf(TenantIsolationException.class);
    }

    @Test
    void aNewRecordWithoutAnOwnerBelongsToTheCallersCompanyNotTheBranch() {
        CallerContext.set(new Caller("branch-1", "parent-1", "Parent", false, false));
        Owned record = recordOf(null);

        TenantGuard.checkPersist(record);

        assertThat(record.getTenantId()).isEqualTo("parent-1");
    }

    @Test
    void inOperatorScopeAnyOwnerIsPermitted() {
        String result = OperatorScope.call(() -> {
            TenantGuard.checkLoad(recordOf("c2"));
            TenantGuard.checkPersist(recordOf("c2"));
            TenantGuard.checkWrite(recordOf("c2"), "delete");
            return "done";
        });

        assertThat(result).isEqualTo("done");
    }

    @Test
    void inOperatorScopeANewRecordMustNameItsOwner() {
        Owned record = recordOf(null);

        assertThatThrownBy(() -> OperatorScope.call(() -> {
            TenantGuard.checkPersist(record);
            return null;
        })).isInstanceOf(IllegalStateException.class);
        assertThat(record.getTenantId()).isNull();
    }

    @Test
    void theScopeEndsWithTheOutermostCallEvenAfterAFailure() {
        OperatorScope.call(() -> {
            OperatorScope.call(() -> null);
            TenantGuard.checkLoad(recordOf("c2"));
            return null;
        });
        assertThatThrownBy(() -> TenantGuard.checkLoad(recordOf("c2"))).isInstanceOf(TenantIsolationException.class);

        assertThatThrownBy(() -> OperatorScope.call(() -> {
            throw new UnsupportedOperationException();
        })).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> TenantGuard.checkLoad(recordOf("c2"))).isInstanceOf(TenantIsolationException.class);
    }

    @Test
    void theSystemLoginReachesNothingOutsideOperatorScope() {
        CallerContext.set(new Caller(null, null, null, false, true));

        assertThatThrownBy(() -> TenantGuard.checkLoad(recordOf("c1"))).isInstanceOf(TenantIsolationException.class);
        assertThatThrownBy(() -> TenantGuard.checkPersist(recordOf(null))).isInstanceOf(TenantIsolationException.class);
    }

    @Test
    void withoutASignedInCallerNothingIsChecked() {
        CallerContext.clear();

        TenantGuard.checkLoad(recordOf("c2"));
        TenantGuard.checkWrite(recordOf("c2"), "update");
    }
}
