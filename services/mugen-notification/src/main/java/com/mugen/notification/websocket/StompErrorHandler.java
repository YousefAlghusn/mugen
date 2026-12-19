package com.mugen.notification.websocket;

import com.mugen.shared.error.ErrorCode;
import com.mugen.web.error.AppException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompConversionException;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.StompSubProtocolErrorHandler;

import java.util.UUID;

/**
 * Logs each failed STOMP frame once and answers it with an ERROR frame carrying a
 * {@code code} for the client to act on and the {@code errorId} of the log line.
 */
@Slf4j
@Component
public class StompErrorHandler extends StompSubProtocolErrorHandler {

    /** {@code clientMessage} is null when the frame could not be parsed. */
    @Override
    public Message<byte[]> handleClientMessageProcessingError(Message<byte[]> clientMessage, Throwable ex) {
        String errorId = UUID.randomUUID().toString();
        // Spring's frame echoes the client's receipt; its message is the raw exception's, replaced below.
        Message<byte[]> errorFrame = super.handleClientMessageProcessingError(clientMessage, ex);

        // Unwrapped because a MessagingException prints the frame it carries, Authorization header included.
        Throwable cause = ex instanceof MessagingException ? ex.getCause() : ex;
        if (cause instanceof StompConversionException) {
            // The type only: the message quotes the unreadable header, which can be the token.
            log.warn("Refused a malformed STOMP frame errorId={} reason={}", errorId, cause.getClass().getSimpleName());
            describe(errorFrame, errorId, ErrorCode.MALFORMED_REQUEST, "The STOMP frame could not be read.");
        } else if (cause instanceof AppException refusal) {
            StompHeaderAccessor refused = StompHeaderAccessor.wrap(clientMessage);
            log.warn("Refused a STOMP frame errorId={} code={} command={} destination={} stompSessionId={}",
                    errorId, refusal.getErrorCode(), refused.getCommand(), refused.getDestination(), refused.getSessionId());
            describe(errorFrame, errorId, refusal.getErrorCode(), refusal.getMessage());
        } else {
            log.error("STOMP frame failed errorId={}", errorId, cause);
            describe(errorFrame, errorId, ErrorCode.INTERNAL_ERROR, "Something failed that should not have.");
        }
        return errorFrame;
    }

    private static void describe(Message<byte[]> errorFrame, String errorId, ErrorCode code, String message) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(errorFrame, StompHeaderAccessor.class);
        accessor.setMessage(message);
        accessor.setNativeHeader("code", code.name());
        accessor.setNativeHeader("errorId", errorId);
    }
}
