package com.aquagrow.api.modules;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.ApplicationModule;
import org.springframework.modulith.core.ApplicationModules;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** farm, finance and warehouse share a JVM, but none may use another's code, except farm their contracts. */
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

    // Without allowedDependencies a module may use every other one, and verify() would pass
    @Test
    void eachModuleMayUseOnlyWhatIsNamedHere() {
        Map<String, List<String>> allowed = Map.of("api", List.of("warehouse :: contract", "finance :: contract"),
                "finance", List.of(), "warehouse", List.of());

        assertThat(modules.stream()).allSatisfy(m -> assertThat(
                m.getBasePackage().getAnnotation(ApplicationModule.class))
                .hasValueSatisfying(a -> assertThat(a.allowedDependencies())
                        .containsExactlyElementsOf(allowed.get(m.getIdentifier().toString()))));
    }

    // Such a class belongs to no module, so verify() would not look at it
    @Test
    void noClassIsOutsideTheModules() {
        assertThat(new ClassFileImporter().withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages("com.aquagrow").stream()
                .filter(c -> c.getPackageName().equals("com.aquagrow")).map(JavaClass::getName)).isEmpty();
    }

    @Test
    void noModuleReachesIntoAnother() {
        modules.verify();
    }

    private String moduleOf(String type) {
        return modules.getModuleByType(type).map(m -> m.getIdentifier().toString()).orElse(null);
    }
}
