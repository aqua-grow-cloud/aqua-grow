package com.aquagrow.api.controller;

import com.aquagrow.api.dto.FeedAccessOverview;
import com.aquagrow.api.dto.FeedAccessRequest;
import com.aquagrow.api.dto.FeedAccessView;
import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.service.FeedAccessService;
import com.aquagrow.warehouse.contract.WarehouseApi;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(FeedAccessController.class)
@TestPropertySource(properties = {
    "spring.security.oauth2.resourceserver.jwt.issuer-uri=http://localhost:8081/realms/aquagrow",
    "cors.allowed-origins=http://localhost:3000"
})
class FeedAccessControllerTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private FeedAccessService service;

    @Test
    @WithMockUser
    void getReturnsTheOverview() throws Exception {
        when(service.overview("b1")).thenReturn(new FeedAccessOverview(true, true, "ACTIVE", true, true,
                List.of(new WarehouseApi.Availability("Grower", new BigDecimal("120"))), List.of(view()), null));

        mockMvc.perform(get("/api/feed-access").param("batchId", "b1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.switchedOn").value(true))
                .andExpect(jsonPath("$.companyStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.availability[0].availableKg").value(120))
                .andExpect(jsonPath("$.accesses[0].id").value("a1"))
                .andExpect(jsonPath("$.accesses[0].tokenHeld").value(true))
                .andExpect(jsonPath("$.accesses[0].feedToken").doesNotExist())
                .andExpect(jsonPath("$.accesses[0].token").doesNotExist());
    }

    @Test
    @WithMockUser
    void postPassesTheKeyAndIgnoresNamesSentByTheBrowser() throws Exception {
        when(service.request(eq("k-1"), any())).thenReturn(view());

        mockMvc.perform(post("/api/feed-access").with(csrf())
                        .header("Idempotency-Key", "k-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"batchId\":\"b1\",\"batchName\":\"Forged\",\"pondNames\":[\"Forged\"],"
                                + "\"feedTypes\":[\"Grower\"],\"expectedKgPerDay\":100,"
                                + "\"validFrom\":\"2026-12-20\",\"validTo\":\"2027-03-01\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("a1"));

        ArgumentCaptor<FeedAccessRequest> sent = ArgumentCaptor.forClass(FeedAccessRequest.class);
        verify(service).request(eq("k-1"), sent.capture());
        assertThat(sent.getValue().toString()).doesNotContain("Forged");
    }

    @Test
    @WithMockUser
    void postNeedsAnIdempotencyKey() throws Exception {
        mockMvc.perform(post("/api/feed-access").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"batchId\":\"b1\",\"feedTypes\":[\"Grower\"],\"expectedKgPerDay\":100,"
                                + "\"validFrom\":\"2026-12-20\",\"validTo\":\"2027-03-01\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    @WithMockUser
    void postValidatesTheRequest() throws Exception {
        mockMvc.perform(post("/api/feed-access").with(csrf())
                        .header("Idempotency-Key", "k-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"batchId\":\"\",\"feedTypes\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.batchId").exists());
        verifyNoInteractions(service);
    }

    @Test
    @WithMockUser
    void aRefusalIsShownWithItsReason() throws Exception {
        when(service.request(eq("k-1"), any())).thenThrow(new BusinessException("This batch has finished"));

        mockMvc.perform(post("/api/feed-access").with(csrf())
                        .header("Idempotency-Key", "k-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"batchId\":\"b1\",\"feedTypes\":[\"Grower\"],\"expectedKgPerDay\":100,"
                                + "\"validFrom\":\"2026-12-20\",\"validTo\":\"2027-03-01\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("This batch has finished"));
    }

    @Test
    @WithMockUser
    void aChangeIsPassedOnAndReturned() throws Exception {
        when(service.change(eq("k-1"), eq("a1"), any())).thenReturn(new WarehouseApi.AccessChange("c1", "a1",
                List.of("Grower"), new BigDecimal("280"), LocalDate.of(2027, 3, 31), "PENDING", null, null));

        mockMvc.perform(change("k-1", 280)).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("c1"))
                .andExpect(jsonPath("$.askedMaxKgPerDay").value(280));
    }

    @Test
    @WithMockUser
    void aChangeNeedsAKeyAndAPositiveMaximum() throws Exception {
        mockMvc.perform(change(null, 280)).andExpect(status().isBadRequest());
        mockMvc.perform(change("k-1", 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.maxKgPerDay").exists());
        verifyNoInteractions(service);
    }

    private static MockHttpServletRequestBuilder change(String key, int maxKg) {
        MockHttpServletRequestBuilder request = post("/api/feed-access/a1/changes").with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"feedTypes\":[\"Grower\"],\"maxKgPerDay\":" + maxKg + ",\"validTo\":\"2027-03-31\"}");
        return key == null ? request : request.header("Idempotency-Key", key);
    }

    private static FeedAccessView view() {
        return new FeedAccessView("a1", "b1", "Batch 7", List.of("North"), List.of("Grower"), new BigDecimal("100"),
                LocalDate.of(2026, 12, 20), LocalDate.of(2027, 3, 1), List.of("Grower"), new BigDecimal("80"),
                LocalDate.of(2026, 12, 20), LocalDate.of(2027, 3, 1), "APPROVED", false, true, false, null, null,
                LocalDate.of(2027, 3, 4), true, true, null);
    }
}
