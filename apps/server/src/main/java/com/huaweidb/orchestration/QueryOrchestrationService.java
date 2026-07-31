package com.huaweidb.orchestration;

import com.huaweidb.contracts.v1.QueryClarificationAnswer;
import com.huaweidb.contracts.v1.QuerySession;
import com.huaweidb.contracts.v1.QuerySessionList;
import com.huaweidb.contracts.v1.QueryStreamEvent;
import com.huaweidb.contracts.v1.QuerySubmissionRequest;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SubjectContext;
import java.util.function.Consumer;

public interface QueryOrchestrationService {

    QuerySession submit(
            QuerySubmissionRequest request, SubjectContext subject, RequestContext requestContext);

    QuerySession clarify(
            String queryId,
            QueryClarificationAnswer answer,
            SubjectContext subject,
            RequestContext requestContext);

    QuerySession get(String queryId, SubjectContext subject);

    QuerySessionList list(SubjectContext subject);

    QuerySession cancel(String queryId, SubjectContext subject);

    void cancelOnDisconnect(String queryId, SubjectContext subject);

    QueryEventSubscription subscribe(
            String queryId,
            SubjectContext subject,
            long afterSequence,
            Consumer<QueryStreamEvent> consumer);

    QueryExport export(String queryId, SubjectContext subject, RequestContext requestContext);
}
