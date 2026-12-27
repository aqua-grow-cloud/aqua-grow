package com.aquagrow.finance.model;

import com.aquagrow.finance.security.TenantGuardListener;
import com.aquagrow.finance.security.TenantOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Filter;

import java.math.BigDecimal;
import java.util.UUID;

/** One worker on a bill. It belongs to the expense the bill made, so a corrected bill has new lines and the old ones stay
 * with what they added up to. The rest of the expense is the company's fee. */
@Entity
@Table(name = "service_bill_lines")
@Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
@EntityListeners(TenantGuardListener.class)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ServiceBillLine implements TenantOwned {

    @Id
    @Builder.Default
    private String id = UUID.randomUUID().toString();

    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    @Column(name = "bill_id", nullable = false)
    private String billId;

    @Column(name = "expense_id", nullable = false)
    private String expenseId;

    @Column(name = "employee_id", nullable = false)
    private String employeeId;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    /** Also tells Spring Data that a record without one is new, though its id is already assigned. */
    @Version
    private Long version;
}
