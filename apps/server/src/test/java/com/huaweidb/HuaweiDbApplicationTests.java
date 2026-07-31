package com.huaweidb;

import static org.assertj.core.api.Assertions.assertThat;

import com.huaweidb.config.QueryOrchestrationProperties;
import com.huaweidb.requestcontext.RequestContextAccessor;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(
        properties = "debug=false",
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class HuaweiDbApplicationTests {

    @Test
    void startsApplicationContext(ApplicationContext context) {
        assertThat(context)
                .isInstanceOfSatisfying(
                        ServletWebServerApplicationContext.class,
                        webContext -> assertThat(webContext.getWebServer().getPort()).isPositive());
        assertThat(AopUtils.isAopProxy(context.getBean(RequestContextAccessor.class))).isFalse();
        assertThat(context.getBean(QueryOrchestrationProperties.class).eventHistoryCapacity())
                .isEqualTo(64);
    }

    @Test
    void keepsMetadataAndAuditDatabasesIsolated(ApplicationContext context) {
        HikariDataSource dataSource = context.getBean("dataSource", HikariDataSource.class);
        HikariDataSource auditDataSource =
                context.getBean("auditDataSource", HikariDataSource.class);
        assertThat(dataSource).isNotSameAs(auditDataSource);
        assertThat(dataSource.getJdbcUrl()).contains("jdbc:h2:mem:metadata");
        assertThat(auditDataSource.getJdbcUrl()).contains("jdbc:h2:mem:audit");
        assertThat(
                        new JdbcTemplate(dataSource)
                                .queryForObject(
                                        "SELECT COUNT(*) FROM metadata.users", Integer.class))
                .isEqualTo(3);
        assertThat(
                        new JdbcTemplate(auditDataSource)
                                .queryForObject(
                                        """
                        SELECT COUNT(*) FROM information_schema.tables
                        WHERE table_schema = 'AUDIT' AND table_name = 'AUDIT_EVENTS'
                        """,
                                        Integer.class))
                .isEqualTo(1);
    }
}
