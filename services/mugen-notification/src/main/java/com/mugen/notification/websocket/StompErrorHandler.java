package com.mugen.notification.websocket;

import com.mugen.shared.error.ErrorCode;
import com.mugen.web.error.AppException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.StompSubProtocolErrorHandler;

/**
 * The STOMP ERROR frame a refused client gets: the {@code code} header and fixed message of
 * the {@link AppException} behind it, as an HTTP problem would carry them.
 * <p>
 * Spring's default sends the wrapping channel exception's text and no code, so the client
 * could not tell a revoked session from an outage.
 */
@Slf4j
@Component
public class StompErrorHandler extends StompSubProtocolErrorHandler {

    static final String CODE_HEADER = "code";
    private static final String UNEXPECTED = "Something failed that should not have.";

    @Override
    public Message<byte[]> handleClientMessageProcessingError(Message<byte[]> clientMessage, Throwable ex) {
        StompHeaderAccessor client = clientMessage == null ? null : StompHeaderAccessor.wrap(clientMessage);
        String stompSessionId = client == null ? null : client.getSessionId();

        AppException refusal = appExceptionIn(ex);
        if (refusal != null) {
            // Already logged at WARN where it was raised, with the ids that explain it.
            return errorFrame(refusal.getErrorCode(), refusal.getMessage(), client);
        }
        log.error("STOMP frame failed unexpectedly stompSessionId={} command={}", stompSessionId,
                client == null ? null : client.getCommand(), ex);
        return errorFrame(ErrorCode.INTERNAL_ERROR, UNEXPECTED, client);
    }

    private static AppException appExceptionIn(Throwable ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof AppException app) {
                return app;
            }
        }
        return null;
    }

    private static Message<byte[]> errorFrame(ErrorCode code, String message, StompHeaderAccessor client) {
        StompHeaderAccessor error = StompHeaderAccessor.create(StompCommand.ERROR);
        error.setMessage(message);
        error.setNativeHeader(CODE_HEADER, code.name());
        if (client != null && client.getReceipt() != null) {
            error.setReceiptId(client.getReceipt());
        }
        error.setLeaveMutable(true);
        MessageHeaders headers = error.getMessageHeaders();
        return MessageBuilder.createMessage(new byte[0], headers);
    }
}
