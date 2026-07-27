package com.huaweidb.queryproxy;

import static org.assertj.core.api.Assertions.assertThat;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = "debug=false")
@ActiveProfiles("test")
class QueryProxyApplicationTests {

    @Test
    void startsWithAnIsolatedReadOnlyPool(ApplicationContext context) {
        HikariDataSource dataSource = context.getBean(HikariDataSource.class);

        assertThat(dataSource.isReadOnly()).isTrue();
        assertThat(dataSource.getMaximumPoolSize()).isBetween(1, 10);
        assertThat(dataSource.getJdbcUrl()).startsWith("jdbc:mysql://");
    }
}
