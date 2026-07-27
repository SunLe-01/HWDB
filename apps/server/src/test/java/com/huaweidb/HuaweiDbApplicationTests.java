package com.huaweidb;

import static org.assertj.core.api.Assertions.assertThat;

import com.huaweidb.requestcontext.RequestContextAccessor;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ApplicationContext;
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
    }
}
