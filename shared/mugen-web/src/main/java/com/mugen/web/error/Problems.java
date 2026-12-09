package com.mugen.web.error;

import com.mugen.shared.error.ErrorCode;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;

/**
 * Builds the one RFC 9457 document every mugen failure is answered with. Stack-neutral,
 * so the servlet handler and the gateway's reactive one cannot drift apart field by field.
 */
public final class Problems {

    /** Extension member: the {@link ErrorCode} a client branches on. */
    public static final String CODE = "code";

    /** Extension member: what a user quotes to support; every log line carries the same id. */
    public static final String TRACE_ID = "traceId";

    /** Extension member, validation failures only: one entry per rejected field. */
    public static final String ERRORS = "errors";

    private Problems() {
    }

    public static ProblemDetail of(HttpStatusCode status, ErrorCode code, String detail, String traceId) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(status, detail);
        body.setType(ApiErrors.typeUri(code));
        HttpStatus known = HttpStatus.resolve(status.value());
        body.setTitle(known != null ? known.getReasonPhrase() : null);
        body.setProperty(CODE, code.name());
        body.setProperty(TRACE_ID, traceId);
        return body;
    }

    /** A bug's 500. The cause stays in the log; the client gets only the id that finds it. */
    public static ProblemDetail unexpected(String traceId) {
        return of(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR,
                "An unexpected error occurred. Quote traceId %s when reporting it.".formatted(traceId), traceId);
    }
}
