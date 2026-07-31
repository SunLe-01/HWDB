package com.huaweidb.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration(proxyBeanMethods = false)
class QueryOrchestrationConfiguration {

    @Bean(name = "queryOrchestrationExecutor")
    AsyncTaskExecutor queryOrchestrationExecutor(QueryOrchestrationProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("query-orchestration-");
        executor.setCorePoolSize(properties.maximumConcurrentQueries());
        executor.setMaxPoolSize(properties.maximumConcurrentQueries());
        executor.setQueueCapacity(properties.queueCapacity());
        executor.setWaitForTasksToCompleteOnShutdown(false);
        executor.setAwaitTerminationSeconds(5);
        executor.initialize();
        return executor;
    }
}
