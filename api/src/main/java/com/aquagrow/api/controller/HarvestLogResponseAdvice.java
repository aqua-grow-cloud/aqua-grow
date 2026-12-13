package com.aquagrow.api.controller;

import com.aquagrow.api.config.SecurityConfig;
import com.aquagrow.api.model.HarvestLog;
import lombok.RequiredArgsConstructor;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;

/**
 * Leaves the money worked out from a harvest out of responses to a harvester-only account (BRD-006). The rate and
 * buyer stay, because the harvester enters them and the edit screen sends them back. The response is copied rather
 * than the entity changed, so nothing can be written back to the database.
 */
@RestControllerAdvice(assignableTypes = HarvestLogController.class)
@RequiredArgsConstructor
public class HarvestLogResponseAdvice implements ResponseBodyAdvice<Object> {

    private static final List<String> HIDDEN_FROM_HARVESTER = List.of("finalRate", "commission", "revenue");

    private final JsonMapper jsonMapper;

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType contentType,
            Class<? extends HttpMessageConverter<?>> converterType, ServerHttpRequest request,
            ServerHttpResponse response) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !SecurityConfig.isHarvesterOnly(authentication)) {
            return body;
        }
        if (body instanceof HarvestLog log) {
            return redact(log);
        }
        if (body instanceof List<?> logs) {
            return logs.stream().map(log -> redact((HarvestLog) log)).toList();
        }
        return body;
    }

    private ObjectNode redact(HarvestLog log) {
        ObjectNode node = jsonMapper.valueToTree(log);
        node.remove(HIDDEN_FROM_HARVESTER);
        return node;
    }
}
