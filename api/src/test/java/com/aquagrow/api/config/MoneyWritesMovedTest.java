package com.aquagrow.api.config;

import com.aquagrow.api.controller.EmployeeController;
import com.aquagrow.api.controller.ExpenditureController;
import com.aquagrow.api.controller.SalaryPaymentController;
import com.aquagrow.api.model.SalaryPayment;
import com.aquagrow.api.repository.BatchRepository;
import com.aquagrow.api.repository.EmployeeRepository;
import com.aquagrow.api.repository.ExpenditureRepository;
import com.aquagrow.api.service.ExpenditureService;
import com.aquagrow.api.service.SalaryPaymentService;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Once finance keeps the money, the api only shows what it had. */
@WebMvcTest({ExpenditureController.class, EmployeeController.class, SalaryPaymentController.class})
@Import(MoneyWritesMovedConfig.class)
@TestPropertySource(properties = {
    "spring.security.oauth2.resourceserver.jwt.issuer-uri=http://localhost:8081/realms/aquagrow",
    "cors.allowed-origins=http://localhost:3000"
})
@WithMockUser
class MoneyWritesMovedTest {

    @Autowired MockMvc mvc;
    @MockitoBean ExpenditureService expenditureService;
    @MockitoBean ExpenditureRepository expenditures;
    @MockitoBean BatchRepository batches;
    @MockitoBean EmployeeRepository employees;
    @MockitoBean SalaryPaymentService salaryPayments;

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request) {
        return request.with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}");
    }

    @Nested
    @TestPropertySource(properties = "finance.owns-money=true")
    class WhenFinanceOwnsTheMoney {

        @Test
        void everyWriteIsRefusedAndSaysWhereToGo() throws Exception {
            for (MockHttpServletRequestBuilder write : List.of(
                    json(post("/api/expenditures")), json(put("/api/expenditures/e1")),
                    json(delete("/api/expenditures/e1")), json(post("/api/employees")), json(put("/api/employees/w1")),
                    json(post("/api/salary-payments")), json(delete("/api/salary-payments/p1")))) {
                mvc.perform(write).andExpect(status().isConflict())
                        .andExpect(jsonPath("$.message").value("Expenses and pay are now kept in the finance app"));
            }
            mvc.perform(multipart("/api/expenditures/import").file("file", "x".getBytes()).with(csrf()))
                    .andExpect(status().isConflict());
            verifyNoInteractions(expenditureService, expenditures, employees, salaryPayments);
        }

        @Test
        void readingStillWorks() throws Exception {
            for (String path : List.of("/api/expenditures", "/api/employees", "/api/salary-payments",
                    "/api/expenditures/export")) {
                mvc.perform(get(path)).andExpect(status().isOk());
            }
        }
    }

    @Nested
    class Otherwise {

        @Test
        void writingWorksAsBefore() throws Exception {
            when(salaryPayments.createSalaryPayment(any(), any(), any(), any(), any())).thenReturn(new SalaryPayment());
            mvc.perform(json(post("/api/expenditures"))).andExpect(status().isOk());
            mvc.perform(json(post("/api/employees"))).andExpect(status().isOk());
            mvc.perform(json(delete("/api/salary-payments/p1"))).andExpect(status().isNoContent());
            verify(salaryPayments).deletePayment("p1");
        }
    }
}
