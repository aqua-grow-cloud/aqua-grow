package com.aquagrow.warehouse.security;

import org.hibernate.Session;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.orm.jpa.AbstractEntityManagerFactoryBean;
import org.springframework.stereotype.Component;

/**
 * Turns the tenant filter on as each session starts for a bound caller: for a request, a transaction (including
 * {@code REQUIRES_NEW}), a query outside one, or work on another thread. Queries that return counts, sums or
 * projections load no entity, so {@link TenantGuard} cannot stand in for the filter there.
 *
 * Inside {@link OperatorScope} new sessions are left unfiltered.
 */
@Component
public class TenantSessionInitializer implements BeanPostProcessor {

    @Override
    public Object postProcessBeforeInitialization(Object bean, String beanName) {
        if (bean instanceof AbstractEntityManagerFactoryBean factory) {
            factory.setEntityManagerInitializer(
                    entityManager -> OperatorScope.applyFilter(entityManager.unwrap(Session.class)));
        }
        return bean;
    }
}
