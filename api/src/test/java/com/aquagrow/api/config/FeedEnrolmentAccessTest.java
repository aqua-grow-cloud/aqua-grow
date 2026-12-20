package com.aquagrow.api.config;

import com.aquagrow.api.controller.FeedAccessController;
import com.aquagrow.api.service.FeedAccessService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Only a company's Admin or Manager may ask to enrol it with the feed warehouse. */
@WebMvcTest(FeedAccessController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
    "spring.security.oauth2.resourceserver.jwt.issuer-uri=http://localhost:8081/realms/aquagrow",
    "cors.allowed-origins=http://localhost:3000"
})
class FeedEnrolmentAccessTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private FeedAccessService service;

    private ResultActions ask(String role, String body) throws Exception {
        return mockMvc.perform(post("/api/feed-access/enrolment")
                // The tenant filter refuses a login without one, whatever its roles
                .with(jwt().jwt(token -> token.claim("tenant_id", "c1"))
                        .authorities(new SimpleGrantedAuthority("ROLE_" + role)))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void anAdminOrManagerAsks() throws Exception {
        ask("Admin", "{\"name\":\"Blue Farm\"}").andExpect(status().isOk());
        ask("Manager", "{\"name\":\"Red Farm\"}").andExpect(status().isOk());

        verify(service).requestEnrolment("Blue Farm");
        verify(service).requestEnrolment("Red Farm");
    }

    @Test
    void anyoneElseIsRefused() throws Exception {
        for (String role : new String[] {"Operator", "feeder", "harvester"}) {
            ask(role, "{\"name\":\"Blue Farm\"}").andExpect(status().isForbidden());
        }
        verifyNoInteractions(service);
    }

    @Test
    void aNameIsNeeded() throws Exception {
        ask("Admin", "{\"name\":\" \"}").andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
}
