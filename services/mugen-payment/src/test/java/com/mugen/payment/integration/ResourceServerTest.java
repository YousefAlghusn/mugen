package com.mugen.payment.integration;

import com.mugen.shared.error.ErrorCode;
import com.mugen.test.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The shared chain on this service, against real Postgres and Redis: payments need a token, the document does not. */
@IntegrationTest
class ResourceServerTest {

    @Autowired private MockMvc mvc;

    @Test
    void aPaymentWithoutATokenIsRefusedAsAProblemDocument() throws Exception {
        mvc.perform(post("/api/v1/payments").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.code").value(ErrorCode.TOKEN_INVALID.name()))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    /** Docs behind a 401 still look fine to a logged-in developer; this is the check that they are not. */
    @Test
    void theApiDocumentIsPublic() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openapi").exists());
    }
}
