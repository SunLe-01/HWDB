package com.huaweidb;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

class ApplicationModuleTests {

    @Test
    void verifiesModuleBoundaries() {
        ApplicationModules.of(
                        HuaweiDbApplication.class,
                        resideOutsideOfPackage("com.huaweidb.contracts.."))
                .verify();
    }
}
