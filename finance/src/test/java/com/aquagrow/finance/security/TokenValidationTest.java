package com.aquagrow.finance.security;

import com.aquagrow.finance.config.SecurityConfig;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real tokens through the real decoder: signature, issuer, audience and time. */
@WebMvcTest(controllers = TokenValidationTest.Probe.class)
@Import({SecurityConfig.class, TokenValidationTest.Probe.class})
class TokenValidationTest {

    private static final String ISSUER = "http://issuer.test/realms/aqua-grow";

    private static final RSAKey KEY = key("trusted");

    private static final HttpServer JWKS = serveKeys();

    @RestController
    static class Probe {
        @GetMapping("/api/me")
        String me() {
            return "ok";
        }
    }

    @Autowired MockMvc mvc;

    @DynamicPropertySource
    static void issuer(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> ISSUER);
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
                () -> "http://127.0.0.1:" + JWKS.getAddress().getPort() + "/certs");
    }

    @AfterAll
    static void stop() {
        JWKS.stop(0);
    }

    private static RSAKey key(String id) {
        try {
            return new RSAKeyGenerator(2048).keyID(id).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static HttpServer serveKeys() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            byte[] body = new JWKSet(KEY.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
            server.createContext("/certs", exchange -> {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String token(RSAKey signer, Consumer<JWTClaimsSet.Builder> change) throws JOSEException {
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience("aqua-grow-finance")
                .claim("tenant_id", "t1")
                .claim("realm_access", Map.of("roles", List.of("Manager")))
                .subject("ravi")
                .issueTime(Date.from(Instant.now()))
                .expirationTime(Date.from(Instant.now().plusSeconds(300)));
        change.accept(claims);
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signer.getKeyID()).build(),
                claims.build());
        jwt.sign(new RSASSASigner(signer));
        return jwt.serialize();
    }

    private void expect(int code, String token) throws Exception {
        mvc.perform(get("/api/me").header("Authorization", "Bearer " + token))
                .andExpect(status().is(code));
    }

    @Test
    void aGoodTokenIsAccepted() throws Exception {
        expect(200, token(KEY, claims -> {
        }));
    }

    @Test
    void anotherSignerIsRefused() throws Exception {
        expect(401, token(key("trusted"), claims -> {
        }));
    }

    @Test
    void anotherIssuerIsRefused() throws Exception {
        expect(401, token(KEY, claims -> claims.issuer("http://elsewhere.test/realms/aqua-grow")));
    }

    @Test
    void anotherAudienceIsRefused() throws Exception {
        expect(401, token(KEY, claims -> claims.audience("aqua-grow-api")));
        expect(401, token(KEY, claims -> claims.audience((String) null)));
    }

    @Test
    void anExpiredOrNotYetValidTokenIsRefused() throws Exception {
        expect(401, token(KEY, claims -> claims.expirationTime(Date.from(Instant.now().minusSeconds(600)))));
        expect(401, token(KEY, claims -> claims.notBeforeTime(Date.from(Instant.now().plusSeconds(600)))));
    }

    @Test
    void theRoleMayComeFromAClientAsInTheApi() throws Exception {
        expect(200, token(KEY, claims -> claims.claim("realm_access", null)
                .claim("resource_access", Map.of("aqua-grow-ui", Map.of("roles", List.of("Admin"))))));
    }

    @Test
    void withoutTheRoleTheAnswerIsForbidden() throws Exception {
        expect(403, token(KEY, claims -> claims.claim("realm_access", Map.of())));
    }
}
