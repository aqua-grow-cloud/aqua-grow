package com.aquagrow.api.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.repository.Repository;
import org.springframework.util.ClassUtils;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A bulk query that clears the persistence context without flushing it first throws away
 * whatever the caller saved earlier in the same transaction, without any error.
 */
class ModifyingQueryTest {

    @Test
    void everyModifyingQueryFlushesBeforeItClears() {
        List<Method> clearing = repositories().stream()
                .flatMap(type -> Arrays.stream(type.getDeclaredMethods()))
                .filter(method -> method.isAnnotationPresent(Modifying.class))
                .filter(method -> method.getAnnotation(Modifying.class).clearAutomatically())
                .toList();

        assertThat(clearing).as("the scan found the queries it is meant to check").isNotEmpty();
        assertThat(clearing)
                .filteredOn(method -> !method.getAnnotation(Modifying.class).flushAutomatically())
                .extracting(method -> method.getDeclaringClass().getSimpleName() + "." + method.getName())
                .isEmpty();
    }

    private static List<Class<?>> repositories() {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false) {
            @Override
            protected boolean isCandidateComponent(AnnotatedBeanDefinition definition) {
                return definition.getMetadata().isInterface();
            }
        };
        scanner.addIncludeFilter(new AssignableTypeFilter(Repository.class));
        return scanner.findCandidateComponents("com.aquagrow.api.repository").stream()
                .<Class<?>>map(definition -> ClassUtils.resolveClassName(
                        definition.getBeanClassName(), ModifyingQueryTest.class.getClassLoader()))
                .toList();
    }
}
