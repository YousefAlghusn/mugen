package com.mugen.notification.unit;

import com.mugen.notification.websocket.StompErrorHandler;
import com.mugen.shared.error.ErrorCode;
import com.mugen.test.UnitTest;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;

import static org.assertj.core.api.Assertions.assertThat;

@UnitTest
class StompErrorHandlerTest {

    /** Whatever broke is in the log, not on the wire. */
    @Test
    void anUnexpectedFailureIsReportedWithoutItsMessage() {
        Message<byte[]> frame = MessageBuilder.createMessage(new byte[0],
                StompHeaderAccessor.create(StompCommand.CONNECT).getMessageHeaders());
        Throwable failure = new MessageDeliveryException(frame, new IllegalStateException("internal detail"));

        StompHeaderAccessor error = StompHeaderAccessor.wrap(new StompErrorHandler()
                .handleClientMessageProcessingError(frame, failure));

        assertThat(error.getFirstNativeHeader("code")).isEqualTo(ErrorCode.INTERNAL_ERROR.name());
        assertThat(error.getMessage()).doesNotContain("internal detail");
    }
}
