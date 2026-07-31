package com.huaweidb.orchestration;

@FunctionalInterface
public interface QueryEventSubscription extends AutoCloseable {

    @Override
    void close();
}
