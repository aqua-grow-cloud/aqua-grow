package com.aquagrow.warehouse.service;

import com.aquagrow.warehouse.exception.BusinessException;
import com.aquagrow.warehouse.model.Company;
import com.aquagrow.warehouse.model.CompanyStatus;
import com.aquagrow.warehouse.repository.CompanyRepository;
import com.aquagrow.warehouse.security.Caller;
import com.aquagrow.warehouse.security.CallerContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Enrolment of client businesses. {@link #enrol}, {@link #switchOn}, {@link #suspend} and {@link #findAll} act on
 * other companies, so the operator calls them inside {@code OperatorScope}.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class CompanyService {

    private final CompanyRepository companyRepository;

    /**
     * Enrols a company. One that was suspended, asked to enrol or was rejected becomes enrolled, under the name
     * given now.
     */
    public Company enrol(String companyId, String name) {
        String id = companyId.trim();
        Company company = companyRepository.findById(id).orElse(null);
        if (company == null) {
            company = Company.builder().tenantId(id).build();
        } else if (company.getStatus() == CompanyStatus.ENROLLED || company.getStatus() == CompanyStatus.ACTIVE) {
            throw new BusinessException("This company is already enrolled");
        }
        log.info("Enrolling company {}", id);
        company.setName(name.trim());
        company.setStatus(CompanyStatus.ENROLLED);
        // Flushed so that a conflicting enrolment fails here, not after the caller has the result
        return companyRepository.saveAndFlush(company);
    }

    /** The caller's company asks to enrol. Asking again while it waits changes nothing. */
    public Company request(String name) {
        String companyId = CallerContext.get().companyId();
        companyRepository.recordRequest(companyId, name.trim());
        Company company = companyRepository.findById(companyId).orElseThrow();
        if (company.getStatus() == CompanyStatus.SUSPENDED) {
            throw new BusinessException("Your company is suspended from the warehouse");
        }
        if (company.getStatus() != CompanyStatus.REQUESTED) {
            throw new BusinessException("This company is already enrolled");
        }
        log.info("Company {} asks to enrol", companyId);
        return company;
    }

    public Company approve(String companyId) {
        return decide(companyId, CompanyStatus.ENROLLED);
    }

    public Company reject(String companyId) {
        return decide(companyId, CompanyStatus.REJECTED);
    }

    public Company switchOn(String companyId) {
        return changeStatus(enrolled(companyId), CompanyStatus.ACTIVE);
    }

    public Company suspend(String companyId) {
        return changeStatus(enrolled(companyId), CompanyStatus.SUSPENDED);
    }

    @Transactional(readOnly = true)
    public List<Company> findAll() {
        return companyRepository.findAll(Sort.by("name"));
    }

    /** The caller's company, if the operator has enrolled it. */
    @Transactional(readOnly = true)
    public Optional<Company> findCurrent() {
        Caller caller = CallerContext.get();
        if (caller == null || caller.companyId() == null) {
            return Optional.empty();
        }
        return companyRepository.findById(caller.companyId());
    }

    /** The caller's company, which must be allowed to make requests. */
    @Transactional(readOnly = true)
    public Company requireEnrolled() {
        Company company = findCurrent()
                .orElseThrow(() -> new BusinessException("Your company is not enrolled with the warehouse"));
        if (company.getStatus() == CompanyStatus.SUSPENDED) {
            throw new BusinessException("Your company is suspended from the warehouse");
        }
        if (awaitsDecision(company)) {
            throw new BusinessException("Your company is not enrolled with the warehouse");
        }
        return company;
    }

    /** Only asked to enrol, whether or not it has been turned down. */
    private static boolean awaitsDecision(Company company) {
        return company.getStatus() == CompanyStatus.REQUESTED || company.getStatus() == CompanyStatus.REJECTED;
    }

    private Company enrolled(String companyId) {
        return companyRepository.findById(companyId)
                .filter(company -> !awaitsDecision(company))
                .orElseThrow(() -> new BusinessException("This company is not enrolled"));
    }

    private Company decide(String companyId, CompanyStatus decision) {
        Company company = companyRepository.findById(companyId)
                .filter(found -> found.getStatus() == CompanyStatus.REQUESTED)
                .orElseThrow(() -> new BusinessException("This company has not asked to enrol"));
        return changeStatus(company, decision);
    }

    private Company changeStatus(Company company, CompanyStatus status) {
        log.info("Company {} changes from {} to {}", company.getTenantId(), company.getStatus(), status);
        company.setStatus(status);
        // Flushed so that a refused or conflicting update fails here, not after the caller has the result
        return companyRepository.saveAndFlush(company);
    }
}
