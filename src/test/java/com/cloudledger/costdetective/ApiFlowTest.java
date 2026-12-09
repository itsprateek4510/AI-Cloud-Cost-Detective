package com.cloudledger.costdetective;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApiFlowTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void devLoginIssuesABearerTokenThatCanCreateAndListAccounts() throws Exception {
        String login = mockMvc.perform(post("/auth/dev/login"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.development_only").value(true))
                .andReturn().getResponse().getContentAsString();
        JsonNode loginBody = objectMapper.readTree(login);
        String token = loginBody.path("access_token").asText();
        assertThat(token).isNotBlank();

        String created = mockMvc.perform(post("/accounts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.external_id").isNotEmpty())
                .andExpect(jsonPath("$.template_path").value("infra/customer-role.yaml"))
                .andReturn().getResponse().getContentAsString();
        long accountId = objectMapper.readTree(created).path("id").asLong();

        mockMvc.perform(get("/accounts").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + accountId + ")]").exists());
    }
}
