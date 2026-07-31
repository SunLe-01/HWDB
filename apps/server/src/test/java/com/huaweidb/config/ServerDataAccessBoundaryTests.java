package com.huaweidb.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Test;
import org.springframework.util.ClassUtils;

class ServerDataAccessBoundaryTests {

    private static final String AUDIT_ADAPTER_PACKAGE = "com.huaweidb.audit.internal";

    @Test
    void doesNotContainMysqlDriver() {
        assertThat(ClassUtils.isPresent("com.mysql.cj.jdbc.Driver", getClass().getClassLoader()))
                .isFalse();
    }

    @Test
    void applicationCodeDoesNotUseJdbcApisDirectly() {
        var applicationClasses = new ClassFileImporter().importPackages("com.huaweidb");

        assertThat(
                        applicationClasses.stream()
                                .flatMap(
                                        javaClass ->
                                                javaClass.getDirectDependenciesFromSelf().stream())
                                .noneMatch(
                                        dependency ->
                                                isJdbcDependency(dependency)
                                                        && !dependency
                                                                .getOriginClass()
                                                                .getPackageName()
                                                                .startsWith(AUDIT_ADAPTER_PACKAGE)))
                .isTrue();
    }

    private static boolean isJdbcDependency(
            com.tngtech.archunit.core.domain.Dependency dependency) {
        String packageName = dependency.getTargetClass().getPackageName();
        return packageName.startsWith("java.sql") || packageName.startsWith("javax.sql");
    }
}
