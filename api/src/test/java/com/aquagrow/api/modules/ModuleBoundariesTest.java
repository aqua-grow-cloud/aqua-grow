package com.aquagrow.api.modules;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.ApplicationModule;
import org.springframework.modulith.core.ApplicationModules;

import static org.assertj.core.api.Assertions.assertThat;

/** farm, finance and warehouse share a JVM, but none may use another's code. */
class ModuleBoundariesTest {
    private final ApplicationModules modules = ApplicationModules.of("com.aquagrow");

    @Test
    void thereAreExactlyThreeModules() {
        assertThat(modules.stream().map(m -> m.getIdentifier().toString()))
                .containsExactlyInAnyOrder("api", "finance", "warehouse");
    }

    // A module whose classes are not on the test classpath would pass every other check
    @Test
    void everyModuleIsReadWithItsClasses() {
        assertThat(moduleOf("com.aquagrow.api.AquaGrowApiApplication")).isEqualTo("api");
        assertThat(moduleOf("com.aquagrow.finance.FinanceApplication")).isEqualTo("finance");
        assertThat(moduleOf("com.aquagrow.warehouse.WarehouseApplication")).isEqualTo("warehouse");
    }

    @Test
    void everyModuleNamesWhatItMayUse() {
        assertThat(modules.stream()).allSatisfy(m -> assertThat(
                m.getBasePackage().getAnnotation(ApplicationModule.class)).isPresent());
    }

    @Test
    void noModuleReachesIntoAnother() {
        modules.verify();
    }

    private String moduleOf(String type) {
        return modules.getModuleByType(type).map(m -> m.getIdentifier().toString()).orElse(null);
    }
}
