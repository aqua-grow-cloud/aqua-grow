package com.aquagrow.api.security;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.hibernate.Session;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Aspect
@Component
public class TenantAspect {

    @PersistenceContext
    private EntityManager entityManager;

    // Pointcut for service methods (assumed transactional boundary)
    // Adjust package name 'com.aquagrow.api.service' as needed for your project
    // structure
    // Or target repositories if services are thin.
    // Ideally, this should run whenever a Session is opened.
    @Before("execution(* com.aquagrow.api.controller..*(..))")
    public void enableTenantFilter() {
        String tenantId = TenantContext.getTenantId();
        // Paths without an open session (WarehousePaths) have no session to filter: their queries name the tenant
        if (tenantId != null && TransactionSynchronizationManager.hasResource(
                entityManager.getEntityManagerFactory())) {
            Session session = entityManager.unwrap(Session.class);
            session.enableFilter("tenantFilter").setParameter("tenantId", tenantId);
        }
    }
}
