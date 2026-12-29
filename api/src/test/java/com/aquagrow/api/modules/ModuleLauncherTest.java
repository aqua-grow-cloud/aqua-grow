package com.aquagrow.api.modules;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModuleLauncherTest {

    @Test
    void startsNothingWhenNoModuleIsNamed() {
        assertThat(ModuleLauncher.start(null)).isEmpty();
        assertThat(ModuleLauncher.start(" ")).isEmpty();
    }

    @Test
    void refusesAnUnknownModule() {
        assertThatThrownBy(() -> ModuleLauncher.start("finance,payroll"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("payroll");
    }
}
