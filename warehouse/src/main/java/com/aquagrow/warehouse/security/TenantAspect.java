package com.aquagrow.warehouse.security;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.hibernate.Session;
import org.springframework.stereotype.Component;

/** Turns the tenant filter on for the request's session before any controller runs. */
@Aspect
@Component
public class TenantAspect {

    @PersistenceContext
    private EntityManager entityManager;

    @Before("execution(* com.aquagrow.warehouse.controller..*(..))")
    public void enableTenantFilter() {
        if (CallerContext.get() != null) {
            OperatorScope.applyFilter(entityManager.unwrap(Session.class));
        }
    }
}
