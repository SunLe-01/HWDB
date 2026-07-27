package com.huaweidb;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

class ApplicationModuleTests {

    @Test
    void verifiesModuleBoundaries() {
        ApplicationModules.of(HuaweiDbApplication.class).verify();
    }
}
