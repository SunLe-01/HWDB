package com.huaweidb.queryproxy;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class QueryProxyApplication {

    public static void main(String[] args) {
        SpringApplication.run(QueryProxyApplication.class, args);
    }
}
