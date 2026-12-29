package com.aquagrow.api.warehouse;

import com.aquagrow.warehouse.contract.WarehouseCompany;
import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.security.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SignedInWarehouseCompanyTest {

    @AfterEach
    void tearDown() {
        TenantContext.clear();
        SecurityContextHolder.clearContext();
    }

    private static void signIn() {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject("u1")
                .claim("tenant_name", "Branch").claim("parent_tenant_name", "Parent").build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    @Test
    void aBranchUserActsForTheParentCompany() {
        signIn();
        TenantContext.setTenantId("b1");
        TenantContext.setParentTenantId("p1");

        assertThat(SignedInWarehouseCompany.current()).isEqualTo(new WarehouseCompany("p1", "b1", "Parent", "u1"));
    }

    @Test
    void withoutASignedInUserThereIsNoCompany() {
        assertThatThrownBy(SignedInWarehouseCompany::current).isInstanceOf(BusinessException.class);
    }
}
