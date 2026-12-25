package com.aquagrow.mcp.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Claude finds the login server only through this document. Without it, the connector falls back to
 * /authorize on the MCP host, which answers 401.
 */
@WebMvcTest
@ContextConfiguration(classes = SecurityConfig.class)
class ProtectedResourceMetadataTest {

    private static final String KEYCLOAK = "https://sso.aqua-grow.cloud/realms/aqua-grow";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void namesKeycloakAsTheAuthorizationServer() throws Exception {
        for (String path : new String[] {
                "/.well-known/oauth-protected-resource",
                "/.well-known/oauth-protected-resource/mcp"}) {
            mockMvc.perform(get(path))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.authorization_servers[0]").value(KEYCLOAK));
        }
    }
}
