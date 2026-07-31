package com.huaweidb.audit.internal;

import com.huaweidb.audit.AuditEventStore;
import com.huaweidb.audit.AuditRecorder;
import com.huaweidb.config.HuaweiDbProperties;
import com.huaweidb.observability.OperationalMetrics;
import com.huaweidb.requestcontext.RequestContextAccessor;
import com.zaxxer.hikari.HikariDataSource;
import io.micrometer.observation.ObservationRegistry;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
class AuditDatabaseConfiguration {

    @Bean(name = "auditDataSource", destroyMethod = "close", defaultCandidate = false)
    HikariDataSource auditDataSource(HuaweiDbProperties properties) {
        HuaweiDbProperties.DatabaseSettings settings = properties.auditDatabase();
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setPoolName("huaweidb-audit");
        dataSource.setJdbcUrl(settings.url());
        dataSource.setUsername(settings.username());
        dataSource.setPassword(settings.password().reveal());
        dataSource.setConnectionTimeout(settings.connectionTimeout().toMillis());
        dataSource.setMaximumPoolSize(3);
        dataSource.setMinimumIdle(0);
        return dataSource;
    }

    @Bean
    AuditRecorder auditRecorder(
            @Qualifier("auditDataSource") HikariDataSource dataSource,
            RequestContextAccessor requestContextAccessor,
            OperationalMetrics operationalMetrics,
            ObservationRegistry observationRegistry) {
        Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration/audit")
                .schemas("audit")
                .createSchemas(true)
                .validateMigrationNaming(true)
                .load()
                .migrate();
        return new JdbcAuditRecorder(
                dataSource, requestContextAccessor, operationalMetrics, observationRegistry);
    }

    @Bean
    AuditEventStore auditEventStore(@Qualifier("auditDataSource") HikariDataSource dataSource) {
        return new JdbcAuditEventStore(dataSource);
    }
}
