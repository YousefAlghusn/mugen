package com.mugen.notification.unit;

import com.mugen.notification.websocket.StompErrorHandler;
import com.mugen.shared.error.ErrorCode;
import com.mugen.test.UnitTest;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;

import static org.assertj.core.api.Assertions.assertThat;

@UnitTest
class StompErrorHandlerTest {

    /** Whatever broke is in the log, not on the wire. */
    @Test
    void anUnexpectedFailureIsReportedWithoutItsMessage() {
        StompHeaderAccessor error = StompHeaderAccessor.wrap(new StompErrorHandler()
                .handleClientMessageProcessingError(null, new IllegalStateException("internal detail")));

        assertThat(error.getFirstNativeHeader("code")).isEqualTo(ErrorCode.INTERNAL_ERROR.name());
        assertThat(error.getMessage()).doesNotContain("internal detail");
    }
}
