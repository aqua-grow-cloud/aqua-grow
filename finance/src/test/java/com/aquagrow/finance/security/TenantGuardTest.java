package com.aquagrow.finance.security;

import com.aquagrow.finance.security.TenantIsolationException.Kind;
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

    @BeforeEach
    void signIn() {
        CallerContext.set(new Caller("t1", null, "ravi"));
    }

    @AfterEach
    void signOut() {
        CallerContext.clear();
    }

    @Test
    void theOwnerIsUnaffected() {
        TenantGuard.checkLoad(recordOf("t1"));
        TenantGuard.checkPersist(recordOf("t1"));
        TenantGuard.checkWrite(recordOf("t1"), "update");
    }

    @Test
    void anotherTenantsRecordIsNotFound() {
        assertThatThrownBy(() -> TenantGuard.checkLoad(recordOf("t2")))
                .isInstanceOfSatisfying(TenantIsolationException.class,
                        e -> assertThat(e.getKind()).isEqualTo(Kind.NOT_FOUND));
    }

    @Test
    void anotherTenantsRecordCannotBeCreatedChangedOrDeleted() {
        assertThatThrownBy(() -> TenantGuard.checkPersist(recordOf("t2")))
                .isInstanceOf(TenantIsolationException.class);
        assertThatThrownBy(() -> TenantGuard.checkWrite(recordOf("t2"), "update"))
                .isInstanceOf(TenantIsolationException.class);
        assertThatThrownBy(() -> TenantGuard.checkWrite(recordOf("t2"), "delete"))
                .isInstanceOf(TenantIsolationException.class);
    }

    @Test
    void aNewRecordWithoutAnOwnerBelongsToTheCaller() {
        Owned record = recordOf(null);

        TenantGuard.checkPersist(record);

        assertThat(record.getTenantId()).isEqualTo("t1");
    }

    /** Neither side of a branch sees the other's money. */
    @Test
    void aBranchAndItsParentAreSeparate() {
        assertThatThrownBy(() -> TenantGuard.checkLoad(recordOf("b1"))).isInstanceOf(TenantIsolationException.class);

        CallerContext.set(new Caller("b1", "t1", "ravi"));
        Owned record = recordOf(null);
        TenantGuard.checkPersist(record);
        assertThat(record.getTenantId()).isEqualTo("b1");
        assertThatThrownBy(() -> TenantGuard.checkLoad(recordOf("t1"))).isInstanceOf(TenantIsolationException.class);
    }

    @Test
    void withoutASignedInCallerNothingIsChecked() {
        CallerContext.clear();

        TenantGuard.checkLoad(recordOf("t2"));
        TenantGuard.checkWrite(recordOf("t2"), "update");
    }
}
