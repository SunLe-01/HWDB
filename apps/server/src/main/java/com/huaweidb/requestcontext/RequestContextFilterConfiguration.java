package com.huaweidb.requestcontext;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

@Configuration(proxyBeanMethods = false)
class RequestContextFilterConfiguration {

    @Bean
    FilterRegistrationBean<RequestContextWebFilter> requestContextFilterRegistration(
            RequestContextAccessor requestContextAccessor) {
        FilterRegistrationBean<RequestContextWebFilter> registration =
                new FilterRegistrationBean<>(new RequestContextWebFilter(requestContextAccessor));
        registration.setName("requestContextWebFilter");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }
}
