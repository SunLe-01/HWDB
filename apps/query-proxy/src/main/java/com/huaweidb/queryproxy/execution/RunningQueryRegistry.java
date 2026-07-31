package com.huaweidb.queryproxy.execution;

import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.queryproxy.api.QueryProxyException;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Component;

@Component
public class RunningQueryRegistry {

    private final ConcurrentMap<QueryKey, Registration> running = new ConcurrentHashMap<>();

    Registration register(String requestId, String queryId, PreparedStatement statement) {
        QueryKey key = new QueryKey(requestId, queryId);
        Registration registration = new Registration(key, statement, running);
        if (running.putIfAbsent(key, registration) != null) {
            throw new QueryProxyException(ErrorCode.REQUEST_VALIDATION_FAILED);
        }
        return registration;
    }

    public boolean cancel(String requestId, String queryId) {
        Registration registration = running.get(new QueryKey(requestId, queryId));
        return registration != null && registration.cancel();
    }

    private record QueryKey(String requestId, String queryId) {

        private QueryKey {
            Objects.requireNonNull(requestId, "requestId");
            Objects.requireNonNull(queryId, "queryId");
        }
    }

    static final class Registration implements AutoCloseable {

        private final QueryKey key;
        private final PreparedStatement statement;
        private final ConcurrentMap<QueryKey, Registration> owner;
        private boolean active = true;
        private boolean cancelled;

        private Registration(
                QueryKey key,
                PreparedStatement statement,
                ConcurrentMap<QueryKey, Registration> owner) {
            this.key = key;
            this.statement = Objects.requireNonNull(statement, "statement");
            this.owner = owner;
        }

        private synchronized boolean cancel() {
            if (!active) {
                return false;
            }
            if (cancelled) {
                return true;
            }
            try {
                statement.cancel();
                cancelled = true;
                return true;
            } catch (SQLException exception) {
                throw new QueryProxyException(ErrorCode.DATASOURCE_ERROR, exception);
            }
        }

        synchronized boolean wasCancelled() {
            return cancelled;
        }

        synchronized boolean finish() {
            active = false;
            owner.remove(key, this);
            return cancelled;
        }

        @Override
        public void close() {
            finish();
        }
    }
}
