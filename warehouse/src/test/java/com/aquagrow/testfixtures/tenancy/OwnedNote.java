package com.aquagrow.testfixtures.tenancy;

import com.aquagrow.warehouse.security.TenantGuardListener;
import com.aquagrow.warehouse.security.TenantOwned;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Filter;

/**
 * A stand-in entity for the tenancy tests. It lives outside {@code com.aquagrow.warehouse} so that the
 * application and the other tests never see it.
 */
@Entity
@Table(name = "owned_notes")
@Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
@EntityListeners(TenantGuardListener.class)
@Data
@NoArgsConstructor
@AllArgsConstructor
public class OwnedNote implements TenantOwned {

    @Id
    private String id;

    private String tenantId;

    private String text;
}
