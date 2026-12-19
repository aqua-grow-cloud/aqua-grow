package com.aquagrow.warehouse.security;

import com.aquagrow.testfixtures.tenancy.OwnedNote;
import com.aquagrow.warehouse.support.PostgresTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The tenant filter and the operator scope against a real database. */
@PostgresTest
@TestPropertySource(properties = "spring.jpa.hibernate.ddl-auto=create")
@Import({TenantAspect.class, OperatorScopeTest.Fixtures.class})
class OperatorScopeTest {

    @TestConfiguration
    @EntityScan(basePackages = {"com.aquagrow.warehouse.model", "com.aquagrow.testfixtures.tenancy"})
    static class Fixtures {
    }

    @Autowired EntityManager em;
    @Autowired TenantAspect aspect;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;

    private TransactionTemplate tx;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        jdbc.update("delete from warehouse.owned_notes");
        jdbc.update("insert into warehouse.owned_notes (id, tenant_id, text) values ('n1', 'c1', 'a'), ('n2', 'c2', 'b')");
        CallerContext.set(new Caller("c1", "c1", "Farm", false, false));
    }

    @AfterEach
    void signOut() {
        CallerContext.clear();
    }

    private List<String> visible() {
        return em.createQuery("select n.id from OwnedNote n order by n.id", String.class).getResultList();
    }

    @Test
    void theFilterIsOffInsideTheScopeAndBackAfterIt() {
        tx.executeWithoutResult(status -> {
            aspect.enableTenantFilter();
            assertThat(visible()).containsExactly("n1");

            assertThat(OperatorScope.call(this::visible)).containsExactly("n1", "n2");

            assertThat(visible()).containsExactly("n1");
        });
    }

    @Test
    void theAspectLeavesTheFilterOffInsideTheScope() {
        tx.executeWithoutResult(status -> OperatorScope.call(() -> {
            aspect.enableTenantFilter();
            assertThat(visible()).containsExactly("n1", "n2");
            return null;
        }));
    }

    @Test
    void changesMadeInTheScopeAreWrittenBeforeItEnds() {
        tx.executeWithoutResult(status -> {
            aspect.enableTenantFilter();
            // The commit comes after the scope has ended, when the guard would refuse another company's record
            OperatorScope.call(() -> {
                em.find(OwnedNote.class, "n2").setText("changed by the operator");
                return null;
            });
        });

        assertThat(jdbc.queryForObject("select text from warehouse.owned_notes where id = 'n2'", String.class))
                .isEqualTo("changed by the operator");
    }

    @Test
    void theSystemLoginSeesNothingOutsideTheScope() {
        CallerContext.set(new Caller(null, null, null, false, true));

        tx.executeWithoutResult(status -> {
            aspect.enableTenantFilter();
            assertThat(visible()).isEmpty();
            assertThat(OperatorScope.call(this::visible)).hasSize(2);
        });
    }
}
