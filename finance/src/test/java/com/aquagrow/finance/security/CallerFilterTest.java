package com.aquagrow.finance.security;

import com.aquagrow.finance.config.SecurityConfig;
import com.aquagrow.finance.controller.MeController;
import com.aquagrow.finance.exception.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static com.aquagrow.finance.support.Logins.branchManager;
import static com.aquagrow.finance.support.Logins.manager;
import static com.aquagrow.finance.support.Logins.managerWithoutTenant;
import static com.aquagrow.finance.support.Logins.role;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {MeController.class, CallerFilterTest.Probe.class})
@Import({SecurityConfig.class, CallerFilterTest.Probe.class})
class CallerFilterTest {

    @RestController
    static class Probe {
        @GetMapping("/api/main-account-only")
        void mainAccountOnly() {
            CallerContext.requireMainAccount();
        }
    }

    @Autowired MockMvc mvc;

    @AfterEach
    void signOut() {
        CallerContext.clear();
    }

    private static Jwt claims(String... pairs) {
        Jwt.Builder builder = Jwt.withTokenValue("token").header("alg", "none").subject("user-id");
        for (int i = 0; i < pairs.length; i += 2) {
            builder.claim(pairs[i], pairs[i + 1]);
        }
        return builder.build();
    }

    @Test
    void aManagerActsForTheTenantInTheToken() throws Exception {
        mvc.perform(get("/api/me").with(manager("t1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tenantId").value("t1"))
                .andExpect(jsonPath("$.branch").value(false));
        mvc.perform(get("/api/me").with(role("Admin", "t1"))).andExpect(status().isOk());
    }

    @Test
    void aBranchIsNotMergedIntoItsParent() throws Exception {
        mvc.perform(get("/api/me").with(branchManager("b1", "p1")))
                .andExpect(jsonPath("$.tenantId").value("b1"))
                .andExpect(jsonPath("$.branch").value(true));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Operator", "harvester", "warehouse-admin", "manager"})
    void everyoneElseIsRefused(String role) throws Exception {
        mvc.perform(get("/api/me").with(role(role, "t1"))).andExpect(status().isForbidden());
    }

    @Test
    void aLoginWithoutATenantIsRefused() throws Exception {
        mvc.perform(get("/api/me").with(managerWithoutTenant())).andExpect(status().isForbidden());
        mvc.perform(get("/api/me").with(manager(" "))).andExpect(status().isForbidden());
    }

    @Test
    void nobodySignedInIsRefused() throws Exception {
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
    }

    /** Actuator serves heap dumps and the log file; only the probes may be reachable, whatever is exposed. */
    @Test
    void onlyTheProbesOfActuatorAreReachable() throws Exception {
        mvc.perform(get("/actuator/heapdump").with(manager("t1"))).andExpect(status().isForbidden());
        mvc.perform(get("/actuator/health")).andExpect(
                result -> assertThat(result.getResponse().getStatus()).isNotIn(401, 403));
    }

    @Test
    void theMainAccountOnlyPartsRefuseABranch() throws Exception {
        mvc.perform(get("/api/main-account-only").with(manager("t1"))).andExpect(status().isOk());
        mvc.perform(get("/api/main-account-only").with(branchManager("b1", "t1")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Only the main farm account can do this"));

        CallerContext.set(new Caller("t1", null, "ravi"));
        assertThatCode(CallerContext::requireMainAccount).doesNotThrowAnyException();
        CallerContext.set(new Caller("b1", "t1", "ravi"));
        assertThatThrownBy(CallerContext::requireMainAccount).isInstanceOf(BusinessException.class);
    }

    @Test
    void theUserNameFallsBackToTheSubject() {
        assertThat(CallerFilter.callerFor(claims("tenant_id", "t1", "preferred_username", "ravi")))
                .isEqualTo(new Caller("t1", null, "ravi"));
        assertThat(CallerFilter.callerFor(claims("tenant_id", "t1")).userName()).isEqualTo("user-id");
    }

    /** Some logins name the tenant itself as the parent. */
    @Test
    void aTenantThatIsItsOwnParentIsNotABranch() {
        assertThat(CallerFilter.callerFor(claims("tenant_id", "t1", "parent_tenant_id", "t1")).isBranch()).isFalse();
        assertThat(CallerFilter.callerFor(claims("tenant_id", "t1", "parent_tenant_id", " ")).isBranch()).isFalse();
    }

    @Test
    void theCallerIsGoneAfterTheRequest() throws Exception {
        mvc.perform(get("/api/me").with(manager("t1"))).andExpect(status().isOk());

        assertThat(CallerContext.get()).isNull();
    }
}
