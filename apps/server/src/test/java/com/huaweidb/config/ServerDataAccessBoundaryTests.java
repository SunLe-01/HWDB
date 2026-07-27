package com.huaweidb.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Test;
import org.springframework.util.ClassUtils;

class ServerDataAccessBoundaryTests {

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
                                                dependency
                                                                .getTargetClass()
                                                                .getPackageName()
                                                                .startsWith("java.sql")
                                                        || dependency
                                                                .getTargetClass()
                                                                .getPackageName()
                                                                .startsWith("javax.sql")))
                .isTrue();
    }
}
