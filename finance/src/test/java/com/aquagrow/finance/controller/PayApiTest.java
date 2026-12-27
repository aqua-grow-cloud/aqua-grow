package com.aquagrow.finance.controller;

import com.aquagrow.finance.support.PostgresContainerConfig;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.Map;
import java.util.UUID;

import static com.aquagrow.finance.support.Logins.branchManager;
import static com.aquagrow.finance.support.Logins.manager;
import static com.aquagrow.finance.support.Logins.role;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The worker, pay and service company endpoints through the whole application. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresContainerConfig.class)
class PayApiTest {

    private static final String WORKER = "{\"name\":\"Ravi\",\"role\":\"Supervisor\",\"monthlySalary\":40000}";

    private static final String ADVANCE = "{\"date\":\"2026-01-05\",\"method\":\"CASH\",\"amount\":15000}";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void clear() {
        for (String table : new String[] {"idempotency_keys", "service_bill_lines", "service_bills",
                "work_coverage", "advances", "payslips", "pay_arrangements", "employees", "service_companies", "payments", "expenses"}) {
            jdbc.update("delete from finance." + table);
        }
    }

    private static MockHttpServletRequestBuilder keyed(MockHttpServletRequestBuilder request, String body) {
        return request.header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private String create(String url, String body) throws Exception {
        return JsonPath.read(mvc.perform(keyed(post(url).with(manager("t1")), body)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.id");
    }

    private static String run(String employeeId) {
        return """
                {"month":"2026-01","lines":[{"employeeId":"%s","base":40000,"bonus":2000,"recover":5000}],
                 "paid":{"date":"2026-01-31","method":"BANK"}}""".formatted(employeeId);
    }

    @Test
    void aWorkerIsPaidWithAnAdvanceKeptBackAndTheSlipIsCancelled() throws Exception {
        String ravi = create("/api/employees", WORKER);
        mvc.perform(keyed(post("/api/employees/{id}/advances", ravi).with(manager("t1")), ADVANCE))
                .andExpect(status().isOk()).andExpect(jsonPath("$.advanceBalance").value(15000));
        String answer = mvc.perform(keyed(post("/api/pay-runs").with(manager("t1")), run(ravi)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payslips[0].month").value("2026-01"))
                .andExpect(jsonPath("$.payslips[0].expense.amount").value(42000))
                .andExpect(jsonPath("$.payslips[0].expense.status").value("PAID"))
                .andReturn().getResponse().getContentAsString();
        mvc.perform(get("/api/pay-runs?month=2026-01").with(manager("t1")))
                .andExpect(jsonPath("$[0].covered").value(true))
                .andExpect(jsonPath("$[0].advanceBalance").value(10000));
        mvc.perform(get("/api/employees/{id}/advances", ravi).with(manager("t1")))
                .andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].kind").value("RECOVERED"));
        mvc.perform(get("/api/payslips?employeeId={id}&month=2026-01", ravi).with(manager("t1")))
                .andExpect(jsonPath("$.length()").value(1));

        String slip = JsonPath.read(answer, "$.payslips[0].id");
        mvc.perform(keyed(post("/api/payslips/{id}/cancel", slip).with(manager("t1")), "{\"reason\":\"Wrong\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.expense.status").value("CANCELLED"));
        mvc.perform(keyed(post("/api/employees/{id}/write-off", ravi).with(manager("t1")),
                        "{\"amount\":15000,\"reason\":\"Left\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.advanceBalance").value(0));
    }

    @Test
    void aRepeatedPayRunPaysOnce() throws Exception {
        String ravi = create("/api/employees", WORKER);
        String body = run(ravi).replace("5000", "0");
        String key = UUID.randomUUID().toString();
        String[] answers = new String[2];
        for (int i = 0; i < 2; i++) {
            answers[i] = mvc.perform(post("/api/pay-runs").with(manager("t1")).header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        }
        assertThat(answers[1]).isEqualTo(answers[0]);
        assertThat(jdbc.queryForObject("select sum(amount) from finance.payments", Integer.class)).isEqualTo(42000);
    }

    @Test
    void aWorkerIsChangedAndMovedToACompany() throws Exception {
        String company = create("/api/service-companies", "{\"name\":\"Sample Services\"}");
        mvc.perform(keyed(put("/api/service-companies/{id}", company).with(manager("t1")),
                "{\"name\":\"Sample Service Co\",\"phone\":\"98480\"}")).andExpect(status().isOk());
        String ravi = create("/api/employees", WORKER);
        mvc.perform(keyed(put("/api/employees/{id}", ravi).with(manager("t1")),
                        "{\"name\":\"Ravi K\",\"monthlySalary\":41000,\"leftOn\":\"2027-01-31\",\"version\":0}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        mvc.perform(keyed(post("/api/employees/{id}/arrangement", ravi).with(manager("t1")),
                        "{\"fromMonth\":\"2026-02\",\"companyId\":\"%s\"}".formatted(company)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.arrangements[0].companyName").value("Sample Service Co"))
                .andExpect(jsonPath("$.arrangements[0].fromMonth").value("2026-02"));
        mvc.perform(get("/api/service-companies").with(manager("t1")))
                .andExpect(jsonPath("$[0].phone").value("98480"));
    }

    private static String bill(String company, String employee, String amount) {
        return """
                {"companyId":"%s","month":"2026-01","lines":[{"employeeId":"%s","amount":%s}],"fee":500,
                 "paid":{"date":"2026-01-31","method":"BANK","amount":1000}}""".formatted(company, employee, amount);
    }

    @Test
    void aBillIsEnteredCorrectedAndCancelled() throws Exception {
        String company = create("/api/service-companies", "{\"name\":\"Sample Services\"}");
        String meena = create("/api/employees", WORKER.replace("}", ",\"companyId\":\"" + company + "\"}"));
        String made = mvc.perform(keyed(post("/api/service-bills").with(manager("t1")), bill(company, meena, "25000")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expense.amount").value(25500))
                .andExpect(jsonPath("$.expense.due").value(24500))
                .andExpect(jsonPath("$.fee").value(500))
                .andExpect(jsonPath("$.lines[0].employeeName").value("Ravi"))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(made, "$.id");
        String expense = JsonPath.read(made, "$.expense.id");
        String correction = "{\"expenseId\":\"" + expense + "\",\"reason\":\"x\",\"bill\":"
                + bill(company, meena, "20000").replaceAll(",\\s+\"paid\".*", "}") + "}";

        RequestPostProcessor branch = branchManager("t1", "main");
        mvc.perform(get("/api/service-bills").with(branch)).andExpect(status().isForbidden());
        mvc.perform(keyed(post("/api/service-bills").with(branch), bill(company, meena, "1")))
                .andExpect(status().isForbidden());
        mvc.perform(keyed(post("/api/service-bills/{id}/correct", id).with(branch), correction))
                .andExpect(status().isForbidden());
        mvc.perform(keyed(post("/api/service-bills/{id}/cancel", id).with(branch), "{\"reason\":\"x\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/service-bills").with(manager("t2"))).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(keyed(post("/api/service-bills").with(manager("t2")), bill(company, meena, "1")))
                .andExpect(status().isNotFound());
        mvc.perform(keyed(post("/api/service-bills/{id}/correct", id).with(manager("t2")), correction))
                .andExpect(status().isNotFound());
        mvc.perform(keyed(post("/api/service-bills/{id}/cancel", id).with(manager("t2")), "{\"reason\":\"x\"}"))
                .andExpect(status().isNotFound());

        mvc.perform(keyed(post("/api/service-bills/{id}/correct", id).with(manager("t1")), correction))
                .andExpect(status().isOk()).andExpect(jsonPath("$.expense.due").value(19500));
        mvc.perform(keyed(post("/api/service-bills/{id}/cancel", id).with(manager("t1")), "{\"reason\":\"x\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/service-bills").with(manager("t1")))
                .andExpect(jsonPath("$[0].lines[0].amount").value(20000));
    }

    @Test
    void nothingIsReachableByABranchAnotherFarmOrAnOperator() throws Exception {
        String ravi = create("/api/employees", WORKER);
        String company = create("/api/service-companies", "{\"name\":\"Sample Services\"}");
        mvc.perform(keyed(post("/api/employees/{id}/advances", ravi).with(manager("t1")), ADVANCE));
        String slip = JsonPath.read(mvc.perform(keyed(post("/api/pay-runs").with(manager("t1")), run(ravi)))
                .andReturn().getResponse().getContentAsString(), "$.payslips[0].id");
        String advance = jdbc.queryForObject("select id from finance.advances where kind = 'GIVEN'", String.class);
        String reason = "{\"reason\":\"x\"}";
        Map<String, String> posts = Map.of(
                "/api/employees/" + ravi + "/arrangement", "{\"fromMonth\":\"2026-03\"}",
                "/api/employees/" + ravi + "/advances", ADVANCE,
                "/api/employees/" + ravi + "/write-off", "{\"amount\":1,\"reason\":\"x\"}",
                "/api/advances/" + advance + "/reverse", reason,
                "/api/payslips/" + slip + "/cancel", reason,
                "/api/pay-runs", run(ravi));
        Map<String, String> puts = Map.of(
                "/api/employees/" + ravi, WORKER.replace("}", ",\"version\":0}"),
                "/api/service-companies/" + company, "{\"name\":\"X\"}");
        String[] lists = {"/api/employees", "/api/pay-runs?month=2026-01", "/api/payslips", "/api/service-companies"};

        for (RequestPostProcessor refused : new RequestPostProcessor[] {
                branchManager("t1", "main"), role("Operator", "t1")}) {
            for (var e : posts.entrySet()) {
                mvc.perform(keyed(post(e.getKey()).with(refused), e.getValue())).andExpect(status().isForbidden());
            }
            for (var e : puts.entrySet()) {
                mvc.perform(keyed(put(e.getKey()).with(refused), e.getValue())).andExpect(status().isForbidden());
            }
            for (String url : new String[] {"/api/employees", "/api/service-companies"}) {
                mvc.perform(keyed(post(url).with(refused), WORKER)).andExpect(status().isForbidden());
            }
            for (String url : lists) {
                mvc.perform(get(url).with(refused)).andExpect(status().isForbidden());
            }
            mvc.perform(get("/api/employees/{id}/advances", ravi).with(refused)).andExpect(status().isForbidden());
        }
        for (var e : posts.entrySet()) {
            mvc.perform(keyed(post(e.getKey()).with(manager("t2")), e.getValue())).andExpect(status().isNotFound());
        }
        for (var e : puts.entrySet()) {
            mvc.perform(keyed(put(e.getKey()).with(manager("t2")), e.getValue())).andExpect(status().isNotFound());
        }
        for (String url : lists) {
            mvc.perform(get(url).with(manager("t2"))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(0));
        }
        mvc.perform(get("/api/employees/{id}/advances", ravi).with(manager("t2"))).andExpect(status().isNotFound());
        mvc.perform(keyed(post("/api/employees").with(manager("t2")),
                WORKER.replace("}", ",\"companyId\":\"" + company + "\"}"))).andExpect(status().isNotFound());
    }

    @Test
    void theListOfWhatIsWaitingIsForManagersAndForTheirOwnFarm() throws Exception {
        create("/api/employees", WORKER);

        mvc.perform(get("/api/to-do").with(manager("t1"))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].kind").value("PAY_NOT_CONFIRMED"))
                .andExpect(jsonPath("$[0].workers").value(1));
        mvc.perform(get("/api/to-do").with(branchManager("t1", "main"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/to-do").with(manager("t2"))).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/to-do").with(role("Operator", "t1"))).andExpect(status().isForbidden());
    }

    @Test
    void wrongRequestsAreRefusedWithAMessage() throws Exception {
        mvc.perform(keyed(post("/api/employees").with(manager("t1")), "{}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.name").exists());
        mvc.perform(keyed(post("/api/pay-runs").with(manager("t1")), "{\"month\":\"2026-13\",\"lines\":[null]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(keyed(post("/api/pay-runs").with(manager("t1")), "{\"month\":\"2026-01\",\"lines\":[{}]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/pay-runs?month=x").with(manager("t1"))).andExpect(status().isBadRequest());
    }
}
