package com.aquagrow.api.security;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.hibernate.Session;
import com.aquagrow.api.warehouse.WarehousePaths;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Aspect
@Component
public class TenantAspect {

    private static final AntPathMatcher PATHS = new AntPathMatcher();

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
        // The warehouse paths run without an open session, so there is none to filter: their queries name the
        // tenant. Anywhere else a missing session fails here, as it always did.
        if (tenantId != null && !isWarehousePathWithoutSession()) {
            Session session = entityManager.unwrap(Session.class);
            session.enableFilter("tenantFilter").setParameter("tenantId", tenantId);
        }
    }

    private boolean isWarehousePathWithoutSession() {
        if (TransactionSynchronizationManager.hasResource(entityManager.getEntityManagerFactory())) {
            return false;
        }
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            return false;
        }
        HttpServletRequest request = attributes.getRequest();
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return WarehousePaths.WITHOUT_OPEN_SESSION.stream().anyMatch(pattern -> PATHS.match(pattern, path));
    }
}
