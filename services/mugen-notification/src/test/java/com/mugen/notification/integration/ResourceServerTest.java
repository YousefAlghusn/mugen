package com.mugen.notification.integration;

import com.mugen.notification.support.Tokens;
import com.mugen.shared.error.ErrorCode;
import com.mugen.test.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The real filter chain and decoder on this service: a notification is private to its
 * owner, so nothing under the API answers without mugen-auth's access token.
 */
@IntegrationTest
class ResourceServerTest {

    @Autowired private MockMvc mvc;
    @Autowired private Tokens tokens;

    @Test
    void theInboxWithoutATokenIsRefusedAsAProblemDocument() throws Exception {
        assertRefused(mvc.perform(get("/api/v1/notifications")));
    }

    @Test
    void aRefreshTokenIsNotABearerCredential() throws Exception {
        assertRefused(mvc.perform(get("/api/v1/notifications")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.accessToken().asRefreshToken().value())));
    }

    @Test
    void aTokenSignedByAStrangerIsRefused() throws Exception {
        assertRefused(mvc.perform(get("/api/v1/notifications")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.accessToken().signedByAStranger().value())));
    }

    /** The other direction: without it, a decoder refusing every token would pass the three above. */
    @Test
    void anAccessTokenFromMugenAuthPassesTheChain() throws Exception {
        int status = mvc.perform(get("/api/v1/notifications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.accessToken().value()))
                .andReturn().getResponse().getStatus();

        assertThat(status).isNotIn(401, 403);
    }

    /** Docs behind a 401 still look fine to a logged-in developer; this is the check that they are not. */
    @Test
    void theApiDocumentIsPublic() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").exists());
    }

    private static void assertRefused(ResultActions response) throws Exception {
        response.andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.code").value(ErrorCode.TOKEN_INVALID.name()))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }
}
