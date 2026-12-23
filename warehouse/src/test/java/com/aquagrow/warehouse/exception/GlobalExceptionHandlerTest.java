package com.aquagrow.warehouse.exception;

import com.aquagrow.warehouse.config.SecurityConfig;
import com.aquagrow.warehouse.security.TenantIsolationException;
import jakarta.persistence.OptimisticLockException;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.sql.SQLException;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = GlobalExceptionHandlerTest.Probe.class)
@Import({SecurityConfig.class, GlobalExceptionHandlerTest.Probe.class})
class GlobalExceptionHandlerTest {

    @RestController
    static class Probe {
        @PostMapping("/api/operator/errors/write")
        void write(@RequestHeader("Idempotency-Key") String key, @RequestBody Map<String, Object> body) {
        }

        @GetMapping("/api/operator/errors/number")
        void number(@RequestParam int value) {
        }

        @GetMapping("/api/operator/errors/conflict")
        void conflict() {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Already approved");
        }

        @GetMapping("/api/operator/errors/duplicate")
        void duplicate() {
            throw new DataIntegrityViolationException("secret detail");
        }

        @GetMapping("/api/operator/errors/stale")
        void stale() {
            throw new ObjectOptimisticLockingFailureException(Object.class, "secret detail");
        }

        // What a flush by hand throws, which no Spring proxy translates
        @GetMapping("/api/operator/errors/stale-flush")
        void staleFlush() {
            throw new OptimisticLockException("secret detail");
        }

        @GetMapping("/api/operator/errors/duplicate-flush")
        void duplicateFlush() {
            throw new ConstraintViolationException("secret detail", new SQLException("secret detail"), "uq");
        }

        @GetMapping("/api/operator/errors/denied")
        void denied() {
            throw new AccessDeniedException("no");
        }

        @GetMapping("/api/operator/errors/method-denied")
        void methodDenied() {
            throw new AuthorizationDeniedException("no", new AuthorizationDecision(false));
        }

        @GetMapping("/api/operator/errors/isolation")
        void isolation() {
            throw new IllegalStateException(new TenantIsolationException(TenantIsolationException.Kind.NOT_FOUND));
        }

        @GetMapping("/api/operator/errors/broken")
        void broken() {
            throw new IllegalStateException("secret detail");
        }
    }

    @Autowired MockMvc mvc;

    private static RequestPostProcessor operator() {
        return jwt().jwt(j -> j.claim("tenant_id", "c1"))
                .authorities(new SimpleGrantedAuthority("ROLE_warehouse-admin"));
    }

    private void expect(MockHttpServletRequestBuilder request, int status, String type) throws Exception {
        mvc.perform(request.with(operator()))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.type").value(type))
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    void aMissingRequiredHeaderIsABadRequest() throws Exception {
        expect(post("/api/operator/errors/write").contentType(MediaType.APPLICATION_JSON).content("{}"), 400,
                "BUSINESS_ERROR");
    }

    @Test
    void anUnreadableBodyIsABadRequest() throws Exception {
        expect(post("/api/operator/errors/write").header("Idempotency-Key", "k")
                .contentType(MediaType.APPLICATION_JSON).content("{not json"), 400, "BUSINESS_ERROR");
    }

    @Test
    void aParameterOfTheWrongTypeIsABadRequest() throws Exception {
        expect(get("/api/operator/errors/number?value=abc"), 400, "BUSINESS_ERROR");
    }

    @Test
    void otherRequestMistakesKeepTheirStatus() throws Exception {
        expect(get("/api/operator/errors/write"), 405, "BUSINESS_ERROR");
        expect(post("/api/operator/errors/write").header("Idempotency-Key", "k")
                .contentType(MediaType.TEXT_PLAIN).content("x"), 415, "BUSINESS_ERROR");
    }

    @Test
    void anUnknownPathIsNotFound() throws Exception {
        expect(get("/api/operator/errors/nowhere"), 404, "BUSINESS_ERROR");
    }

    @Test
    void aResponseStatusExceptionKeepsItsStatusAndReason() throws Exception {
        expect(get("/api/operator/errors/conflict"), 409, "BUSINESS_ERROR");
        mvc.perform(get("/api/operator/errors/conflict").with(operator()))
                .andExpect(jsonPath("$.message").value("Already approved"));
    }

    @Test
    void aClashWithAnotherChangeIsAConflictAndRevealsNothing() throws Exception {
        for (String path : new String[] {"duplicate", "stale", "stale-flush", "duplicate-flush"}) {
            expect(get("/api/operator/errors/" + path), 409, "BUSINESS_ERROR");
            mvc.perform(get("/api/operator/errors/" + path).with(operator()))
                    .andExpect(jsonPath("$.message").value(not(containsString("secret"))));
        }
    }

    @Test
    void deniedAccessIsForbidden() throws Exception {
        expect(get("/api/operator/errors/denied"), 403, "BUSINESS_ERROR");
        expect(get("/api/operator/errors/method-denied"), 403, "BUSINESS_ERROR");
    }

    @Test
    void aWrappedIsolationErrorIsStillNotFound() throws Exception {
        expect(get("/api/operator/errors/isolation"), 404, "BUSINESS_ERROR");
    }

    @Test
    void anUnexpectedErrorRevealsNothing() throws Exception {
        expect(get("/api/operator/errors/broken"), 500, "SYSTEM_ERROR");
        mvc.perform(get("/api/operator/errors/broken").with(operator()))
                .andExpect(jsonPath("$.message").value("An unexpected error occurred. Please try again later."));
    }
}
