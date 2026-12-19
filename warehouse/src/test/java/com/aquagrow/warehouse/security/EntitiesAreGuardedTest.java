package com.aquagrow.warehouse.security;

import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import org.hibernate.annotations.Filter;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** A new entity must not be able to ship without the tenant filter and guard. */
class EntitiesAreGuardedTest {

    @Test
    void everyEntityHasAnOwnerTheTenantFilterAndTheTenantGuard() throws Exception {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Entity.class));
        List<String> problems = new ArrayList<>();
        for (var bean : scanner.findCandidateComponents("com.aquagrow.warehouse")) {
            Class<?> type = Class.forName(bean.getBeanClassName());
            if (!TenantOwned.class.isAssignableFrom(type)) {
                problems.add(type.getSimpleName() + " does not implement TenantOwned");
            }
            Filter filter = type.getAnnotation(Filter.class);
            if (filter == null || !filter.name().equals("tenantFilter")
                    || !filter.condition().equals("tenant_id = :tenantId")) {
                problems.add(type.getSimpleName() + " does not have the tenant filter");
            }
            EntityListeners listeners = type.getAnnotation(EntityListeners.class);
            if (listeners == null || !Arrays.asList(listeners.value()).contains(TenantGuardListener.class)) {
                problems.add(type.getSimpleName() + " is not guarded by TenantGuardListener");
            }
        }
        assertThat(problems).isEmpty();
    }
}
