package com.aquagrow.api.warehouse;

import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.security.TenantContext;
import com.aquagrow.warehouse.contract.WarehouseCompany;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * The company a warehouse call is made for, taken from the signed-in user and never from the request. The warehouse
 * takes it on trust from the api's service account, so this is where it is decided.
 */
public final class SignedInWarehouseCompany {

    private SignedInWarehouseCompany() {
    }

    /** @throws BusinessException if no user of a company is signed in */
    public static WarehouseCompany current() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        String accountId = TenantContext.getTenantId();
        if (authentication == null || !(authentication.getPrincipal() instanceof Jwt jwt) || accountId == null) {
            throw new BusinessException("Sign in to use the feed warehouse");
        }
        String name = jwt.getClaimAsString(TenantContext.isSubTenant() ? "parent_tenant_name" : "tenant_name");
        return new WarehouseCompany(TenantContext.getEffectiveFeedTenantId(), accountId, name, jwt.getSubject());
    }
}
