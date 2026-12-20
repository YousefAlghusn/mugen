package com.mugen.notification.websocket;

import com.mugen.shared.error.ErrorCode;
import com.mugen.web.error.AppException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.StompSubProtocolErrorHandler;

import java.util.UUID;

/**
 * Logs a frame refused on arrival once and answers it with an ERROR frame carrying a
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

        // The channel wraps whatever our code throws, so a bare exception means Spring could not take the frame.
        if (ex instanceof MessagingException) {
            // The cause only: the wrapper prints the frame it carries, Authorization header included.
            describeProcessingFailure(errorFrame, errorId, StompHeaderAccessor.wrap(clientMessage), ex.getCause());
        } else {
            // The type only: the message quotes what Spring could not read, which can be the token.
            log.warn("Refused a bad STOMP frame errorId={} reason={}", errorId, ex.getClass().getSimpleName());
            describe(errorFrame, errorId, ErrorCode.MALFORMED_REQUEST, "The STOMP frame is malformed or out of order.");
        }
        return errorFrame;
    }

    private static void describeProcessingFailure(Message<byte[]> errorFrame, String errorId, StompHeaderAccessor client, Throwable cause) {
        if (cause instanceof AppException refusal) {
            log.warn("Refused a STOMP frame errorId={} code={} command={} stompSessionId={}",
                    errorId, refusal.getErrorCode(), client.getCommand(), client.getSessionId());
            describe(errorFrame, errorId, refusal.getErrorCode(), refusal.getMessage());
        } else {
            log.error("STOMP frame failed errorId={} command={} stompSessionId={}",
                    errorId, client.getCommand(), client.getSessionId(), cause);
            describe(errorFrame, errorId, ErrorCode.INTERNAL_ERROR, "Something failed that should not have.");
        }
    }

    private static void describe(Message<byte[]> errorFrame, String errorId, ErrorCode code, String message) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(errorFrame, StompHeaderAccessor.class);
        accessor.setMessage(message);
        accessor.setNativeHeader("code", code.name());
        accessor.setNativeHeader("errorId", errorId);
    }
}
