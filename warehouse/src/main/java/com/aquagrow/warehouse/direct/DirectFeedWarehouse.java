package com.aquagrow.warehouse.direct;

import com.aquagrow.warehouse.contract.FeedWarehouse;
import com.aquagrow.warehouse.contract.FeedWarehouseRefusal;
import com.aquagrow.warehouse.contract.WarehouseApi;
import com.aquagrow.warehouse.contract.WarehouseCompany;
import com.aquagrow.warehouse.controller.AccessController;
import com.aquagrow.warehouse.controller.AvailabilityController;
import com.aquagrow.warehouse.controller.DrawController;
import com.aquagrow.warehouse.controller.EnrolmentController;
import com.aquagrow.warehouse.controller.MeController;
import com.aquagrow.warehouse.controller.SystemController;
import com.aquagrow.warehouse.dto.AccessChangeRequest;
import com.aquagrow.warehouse.dto.AccessRequest;
import com.aquagrow.warehouse.dto.CancelDrawRequest;
import com.aquagrow.warehouse.dto.DrawRequest;
import com.aquagrow.warehouse.dto.EnrolmentRequest;
import com.aquagrow.warehouse.dto.ErrorResponse;
import com.aquagrow.warehouse.dto.ReturnRequest;
import com.aquagrow.warehouse.dto.SystemCloseRequest;
import com.aquagrow.warehouse.dto.SystemReturnRequest;
import com.aquagrow.warehouse.exception.GlobalExceptionHandler;
import com.aquagrow.warehouse.security.Caller;
import com.aquagrow.warehouse.security.CallerContext;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.ReflectionUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.method.annotation.ExceptionHandlerMethodResolver;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.exc.InvalidDefinitionException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Supplier;

/**
 * Answers farm's calls from within the process as the REST API would, through the same controllers. This class adds
 * only what the web layer does around them: it binds the caller, reads and validates bodies, and turns exceptions
 * into refusals with the status and message of the REST answer.
 * <p>
 * It takes the company on trust, as the REST API does from the service account, and offers nothing that account may
 * not reach.
 * <p>
 * A call needs a thread without a caller, transaction or session. The warehouse would take another module's session
 * for its own, so on such a thread every call throws an {@link IllegalStateException} and changes nothing.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class DirectFeedWarehouse implements FeedWarehouse {

    private static final int MAX_ID_LENGTH = 255;

    /** The recovery calls: the api itself, for the company named in the request. */
    private static final Caller SYSTEM = new Caller(null, null, null, false, true);

    private static final ExceptionHandlerMethodResolver HANDLERS =
            new ExceptionHandlerMethodResolver(GlobalExceptionHandler.class);

    private final MeController me;
    private final EnrolmentController enrolment;
    private final AvailabilityController availability;
    private final AccessController accesses;
    private final DrawController draws;
    private final SystemController system;
    private final GlobalExceptionHandler exceptionHandler;
    private final JsonMapper json;
    private final Validator validator;

    @Override
    public String me(WarehouseCompany company) {
        return forCompany(company, "me", () -> me.me().status());
    }

    @Override
    public String requestEnrolment(WarehouseCompany company, String name) {
        return forCompany(company, "requestEnrolment",
                () -> enrolment.request(valid(new EnrolmentRequest(name))).status());
    }

    @Override
    public List<WarehouseApi.Availability> availability(WarehouseCompany company) {
        return answers(WarehouseApi.Availability.class, forCompany(company, "availability", availability::mine));
    }

    @Override
    public WarehouseApi.Access requestAccess(WarehouseCompany company, String key, String jsonBody) {
        return answer(WarehouseApi.Access.class, forCompany(company, "requestAccess",
                () -> accesses.request(key(key), valid(read(jsonBody, AccessRequest.class)))));
    }

    @Override
    public WarehouseApi.AccessChange changeAccess(WarehouseCompany company, String key, String accessId,
                                                  WarehouseApi.AccessChangeRequest request) {
        return answer(WarehouseApi.AccessChange.class, forCompany(company, "changeAccess",
                () -> accesses.change(key(key), accessId,
                        valid(read(json.writeValueAsString(request), AccessChangeRequest.class)))));
    }

    @Override
    public List<WarehouseApi.Access> myAccesses(WarehouseCompany company) {
        return answers(WarehouseApi.Access.class, forCompany(company, "myAccesses", accesses::mine));
    }

    @Override
    public String collectToken(WarehouseCompany company, String accessId) {
        return forCompany(company, "collectToken", () -> accesses.collectToken(accessId).getBody().token());
    }

    @Override
    public WarehouseApi.DrawResult draw(WarehouseCompany company, String key, String feedToken, String jsonBody) {
        return answer(WarehouseApi.DrawResult.class, forCompany(company, "draw",
                () -> draws.draw(key(key), header(feedToken), read(jsonBody, DrawRequest.class))));
    }

    @Override
    public WarehouseApi.ReturnResult returnFeed(WarehouseCompany company, String key, String issueId,
                                                BigDecimal kg) {
        return answer(WarehouseApi.ReturnResult.class, forCompany(company, "returnFeed",
                () -> draws.giveBack(key(key), issueId, new ReturnRequest(kg))));
    }

    @Override
    public WarehouseApi.DrawResult systemCancelDraw(String companyId, String key) {
        // The key is in the body here, not in a header
        return answer(WarehouseApi.DrawResult.class,
                forSystem(() -> system.cancel(new CancelDrawRequest(companyId, key))));
    }

    @Override
    public WarehouseApi.ReturnResult systemReturn(String key, String companyId, String issueId, BigDecimal kg) {
        return answer(WarehouseApi.ReturnResult.class,
                forSystem(() -> system.giveBack(key(key), issueId, new SystemReturnRequest(companyId, kg))));
    }

    @Override
    public WarehouseApi.Access systemCloseAccess(String companyId, String accessId) {
        return answer(WarehouseApi.Access.class,
                forSystem(() -> system.close(accessId, new SystemCloseRequest(companyId))));
    }

    /** As {@code CallerFilter} does for the service account's headers. */
    private <T> T forCompany(WarehouseCompany company, String method, Supplier<T> call) {
        requireFreeThread();
        String companyId = named(company.companyId());
        if (companyId == null) {
            log.warn("No company for a direct call: {}", method);
            throw new FeedWarehouseRefusal(403, "No company named");
        }
        String accountId = named(company.accountId());
        Caller caller = new Caller(accountId != null ? accountId : companyId, companyId,
                named(company.companyName()), false, true);
        log.info("Direct call for company {}, account {}, user {}: {}", caller.companyId(), caller.accountId(),
                named(company.userId()), method);
        return as(caller, call);
    }

    private <T> T forSystem(Supplier<T> call) {
        requireFreeThread();
        return as(SYSTEM, call);
    }

    /** These thread-bound states are shared by all modules in the process. */
    private static void requireFreeThread() {
        if (CallerContext.get() != null || TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()
                || TransactionSynchronizationManager.getResourceMap().values().stream()
                        .anyMatch(EntityManagerHolder.class::isInstance)) {
            throw new IllegalStateException(
                    "The warehouse must be called on a thread without a caller, transaction or session");
        }
    }

    private <T> T as(Caller caller, Supplier<T> call) {
        CallerContext.set(caller);
        try {
            return call.get();
        } catch (FeedWarehouseRefusal refusal) {
            throw refusal;
        } catch (RuntimeException e) {
            ResponseEntity<?> answer = restAnswer(e);
            if (answer.getStatusCode().is4xxClientError() && answer.getBody() instanceof ErrorResponse error) {
                throw new FeedWarehouseRefusal(answer.getStatusCode().value(), error.getMessage());
            }
            throw e;
        } finally {
            CallerContext.clear();
        }
    }

    /** What the REST API answers to this exception, by the handler method that Spring MVC would choose. */
    private ResponseEntity<?> restAnswer(RuntimeException exception) {
        // None of them reads the request, so there is none
        return (ResponseEntity<?>) ReflectionUtils.invokeMethod(
                HANDLERS.resolveMethodByThrowable(exception), exceptionHandler, exception, null);
    }

    /** The body as Spring MVC reads it: missing or {@code null} is as unreadable as broken JSON. */
    private <T> T read(String body, Class<T> type) {
        T request = null;
        if (body != null) {
            try {
                request = json.readValue(body.getBytes(StandardCharsets.UTF_8), type);
            } catch (InvalidDefinitionException e) {
                // The type is at fault, not the body: over REST a 500
                throw e;
            } catch (JacksonException e) {
                log.debug("Unreadable {}", type.getSimpleName(), e);
            }
        }
        if (request == null) {
            throw new FeedWarehouseRefusal(400, "Failed to read request");
        }
        return request;
    }

    private <T> T valid(T request) {
        if (!validator.validate(request).isEmpty()) {
            throw new FeedWarehouseRefusal(400, "Validation failed. Please check the highlighted fields.");
        }
        return request;
    }

    /** Through JSON, as over REST, so that both paths give farm equal answers. */
    private <T> T answer(Class<T> type, Object answer) {
        return json.readValue(json.writeValueAsBytes(answer), type);
    }

    private <T> List<T> answers(Class<T> type, List<?> answers) {
        return json.readerForListOf(type).readValue(json.writeValueAsBytes(answers));
    }

    private static String key(String key) {
        if (key == null) {
            throw new FeedWarehouseRefusal(400, "Required header 'Idempotency-Key' is not present.");
        }
        return header(key);
    }

    /** The server strips the blanks around a header's value. */
    private static String header(String value) {
        return value == null ? null : value.trim();
    }

    /** An id or name, or null if there is none or it is too long. */
    private static String named(String value) {
        return StringUtils.hasText(value) && value.trim().length() <= MAX_ID_LENGTH ? value.trim() : null;
    }
}
