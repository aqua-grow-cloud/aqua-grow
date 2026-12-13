package com.aquagrow.api.service;

import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.model.*;
import com.aquagrow.api.repository.*;
import com.aquagrow.api.security.TenantContext;
import com.aquagrow.api.support.PostgresTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Salary, feed order and spending writes, as committed to the database. */
@PostgresTest
@Import({SalaryPaymentService.class, FeedOrderService.class, ExpenditureService.class})
class MoneyPersistenceTest {

    private static final String TENANT = "tenant-1";
    private static final LocalDate PAY_DAY = LocalDate.of(2026, 1, 31);

    @Autowired private SalaryPaymentService salaryPaymentService;
    @Autowired private FeedOrderService feedOrderService;
    @Autowired private ExpenditureService expenditureService;
    @Autowired private SalaryPaymentRepository salaryPaymentRepository;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private SupplierRepository supplierRepository;
    @Autowired private FeedOrderRepository feedOrderRepository;
    @Autowired private FeedStockRepository feedStockRepository;
    @Autowired private ExpenditureRepository expenditureRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("TRUNCATE salary_payments, employees, feed_orders, feed_stock, suppliers, "
                + "expenditures CASCADE");
        TenantContext.setTenantId(TENANT);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void createSalaryPayment_persistsPaymentAndClearsAdvance() {
        String employeeId = employee();

        salaryPaymentService.createSalaryPayment(employeeId, PAY_DAY, 1000.0, 500.0, 0.0);

        assertThat(salaryPaymentRepository.findAll())
                .extracting(SalaryPayment::getNetAmount).containsExactly(500.0);
        assertThat(employeeRepository.findById(employeeId).orElseThrow().getAdvanceTaken()).isEqualTo(0.0);
    }

    @Test
    void createSalaryPayment_twiceInAMonth_keepsOne() {
        String employeeId = employee();
        salaryPaymentService.createSalaryPayment(employeeId, PAY_DAY, 1000.0, 500.0, 0.0);

        assertThatThrownBy(() -> salaryPaymentService.createSalaryPayment(employeeId, PAY_DAY, 1000.0, 0.0, 0.0))
                .isInstanceOf(BusinessException.class);
        assertThat(salaryPaymentRepository.count()).isEqualTo(1);
    }

    @Test
    void receiveOrder_persistsStatusAndAddsStock() {
        String stockId = stock();
        String orderId = order();

        feedOrderService.receiveOrder(orderId);

        assertThat(feedOrderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.RECEIVED);
        assertThat(feedStockRepository.findById(stockId).orElseThrow().getCurrentStock()).isEqualTo(140.0);
    }

    @Test
    void receiveOrder_twice_addsStockOnce() {
        String stockId = stock();
        String orderId = order();

        feedOrderService.receiveOrder(orderId);
        feedOrderService.receiveOrder(orderId);

        assertThat(feedStockRepository.findById(stockId).orElseThrow().getCurrentStock()).isEqualTo(140.0);
    }

    @Test
    void logExpenditure_persists() {
        expenditureService.logExpenditure(Expenditure.builder().category("Feed").amount(250.0).build());

        assertThat(expenditureRepository.findAll())
                .extracting(Expenditure::getAmount, Expenditure::getTenantId)
                .containsExactly(org.assertj.core.api.Assertions.tuple(250.0, TENANT));
    }

    private String employee() {
        return employeeRepository.save(Employee.builder()
                .name("Ravi").tenantId(TENANT).salary(1000.0).advanceTaken(500.0).status("Active").build()).getId();
    }

    private String stock() {
        return feedStockRepository.save(FeedStock.builder()
                .feedType("Grower").currentStock(100.0).threshold(10.0).tenantId(TENANT).build()).getId();
    }

    private String order() {
        String supplierId = supplierRepository.save(Supplier.builder().name("Feeds Co").tenantId(TENANT).build())
                .getId();
        return feedOrderRepository.save(FeedOrder.builder()
                .feedType("Grower").quantity(40.0).supplierId(supplierId).tenantId(TENANT).build()).getId();
    }
}
