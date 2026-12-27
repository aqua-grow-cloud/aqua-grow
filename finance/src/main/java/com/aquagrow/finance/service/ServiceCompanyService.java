package com.aquagrow.finance.service;

import com.aquagrow.finance.exception.BusinessException;
import com.aquagrow.finance.exception.NotFoundException;
import com.aquagrow.finance.model.ServiceCompany;
import com.aquagrow.finance.repository.ServiceCompanyRepository;
import com.aquagrow.finance.security.Caller;
import com.aquagrow.finance.security.CallerContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

/** The companies that supply workers to the farm. */
@Service
@RequiredArgsConstructor
@Transactional
public class ServiceCompanyService {

    private final ServiceCompanyRepository companies;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<ServiceCompany> list() {
        return companies.findAllByOrderByNameAscIdAsc();
    }

    public ServiceCompany create(String name, String phone) {
        String checked = requireFree(name, null);
        Caller caller = CallerContext.require();
        return companies.save(ServiceCompany.builder()
                .tenantId(caller.tenantId())
                .name(checked)
                .phone(phone(phone))
                .createdAt(clock.instant())
                .createdBy(caller.userName())
                .build());
    }

    public ServiceCompany update(String id, String name, String phone) {
        ServiceCompany company = companies.findById(id).orElseThrow(NotFoundException::new);
        company.setName(requireFree(name, id));
        company.setPhone(phone(phone));
        return company;
    }

    private static String phone(String phone) {
        return ExpenseService.text(phone, ExpenseService.MAX_TEXT, "phone number");
    }

    /** Two companies of one name could not be told apart when choosing one. */
    private String requireFree(String name, String ownId) {
        String checked = ExpenseService.required(name, "name");
        companies.findFirstByNameIgnoreCase(checked).filter(other -> !other.getId().equals(ownId)).ifPresent(other -> {
            throw new BusinessException("There is already a company called " + other.getName());
        });
        return checked;
    }
}
