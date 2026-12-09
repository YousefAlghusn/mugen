package com.mugen.user.integration;

import com.mugen.test.IntegrationTest;
import com.mugen.user.support.Profiles;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** An edit is stored as the user meant it, read back by somebody else: the write is a dirty check the transaction commits. */
@IntegrationTest
class ProfileUpdateTest {

    @Autowired private MockMvc mvc;
    @Autowired private Profiles profiles;

    @Test
    void anEditIsStoredTrimmedAndABlankBioClearsIt() throws Exception {
        Profiles.Person person = profiles.registered();
        edit(person, "{\"displayName\":\"Old\",\"bio\":\"was here\"}");

        edit(person, "{\"displayName\":\"  Yousef  \",\"bio\":\"   \"}");

        mvc.perform(get("/api/v1/users/{id}", person.userId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Yousef"))
                .andExpect(jsonPath("$.bio").doesNotExist());
    }

    private void edit(Profiles.Person person, String body) throws Exception {
        mvc.perform(patch("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, person.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());
    }
}
