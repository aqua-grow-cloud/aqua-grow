package com.aquagrow.api.warehouse;

import com.aquagrow.api.exception.BusinessException;
import com.aquagrow.api.exception.WarehouseRefusalException;
import com.aquagrow.api.exception.WarehouseUnavailableException;
import com.aquagrow.api.security.TenantContext;
import com.aquagrow.api.warehouse.FakeFeedWarehouse.Call;
import com.aquagrow.warehouse.contract.FeedWarehouse;
import com.aquagrow.warehouse.contract.FeedWarehouseRefusal;
import com.aquagrow.warehouse.contract.WarehouseApi;
import com.aquagrow.warehouse.contract.WarehouseCompany;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.WriterAppender;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** A test that waits does so for an event. The limit is only there to end a test that would hang. */
@Timeout(120)
class DirectWarehouseClientTest {

    private static final WarehouseCompany COMPANY = new WarehouseCompany("c1", "a1", "Company", "u1");
    private static final Duration SHORT = Duration.ofMillis(100);
    private static final int THREADS = 5;

    private static final InheritableThreadLocal<String> INHERITABLE = new InheritableThreadLocal<>();

    private final FakeFeedWarehouse warehouse = new FakeFeedWarehouse();
    private final WarehouseProperties properties = new WarehouseProperties();
    private final CountDownLatch released = new CountDownLatch(1);
    private DirectWarehouseClient client;

    @BeforeEach
    void setUp() {
        properties.setDirect(true);
        properties.setReadTimeout(Duration.ofSeconds(60));
        properties.setRetryBackoff(Duration.ofMillis(1));
        client = clientFor(() -> COMPANY);
    }

    @AfterEach
    void tearDown() {
        Thread.interrupted();
        released.countDown();
        client.close();
        TransactionSynchronizationManager.clear();
        TenantContext.clear();
        SecurityContextHolder.clearContext();
        INHERITABLE.remove();
    }

    private DirectWarehouseClient clientFor(Supplier<WarehouseCompany> company) {
        return new DirectWarehouseClient(warehouse, properties, company);
    }

    // ---- What reaches the warehouse ----

    @Test
    void nothingOfFarmReachesTheWarehouse() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
        Object key = new Object();
        TransactionSynchronizationManager.bindResource(key, "session");
        TenantContext.setTenantId("a1");
        TenantContext.setParentTenantId("c1");
        signIn();
        INHERITABLE.set("farm");
        AtomicReference<List<Object>> seen = new AtomicReference<>();
        warehouse.answer = call -> {
            seen.set(Arrays.asList(TransactionSynchronizationManager.isActualTransactionActive(),
                    TransactionSynchronizationManager.isSynchronizationActive(),
                    TransactionSynchronizationManager.getResourceMap().size(), TenantContext.getTenantId(),
                    TenantContext.getParentTenantId(), SecurityContextHolder.getContext().getAuthentication(),
                    INHERITABLE.get()));
            return "ACTIVE";
        };

        try {
            assertThat(client.me()).isEqualTo("ACTIVE");
        } finally {
            TransactionSynchronizationManager.unbindResource(key);
        }

        assertThat(seen.get()).containsExactly(false, false, 0, null, null, null, null);
    }

    @Test
    void theCompanyIsReadOnTheCallersThread() {
        client.close();
        client = clientFor(SignedInWarehouseCompany::current);
        TenantContext.setTenantId("a1");
        TenantContext.setParentTenantId("c1");
        signIn();
        warehouse.answer = call -> "ACTIVE";

        client.me();

        assertThat(warehouse.calls).containsExactly(Call.of("me", new WarehouseCompany("c1", "a1", "Parent", "u1")));
    }

    @Test
    void withoutASignedInUserTheWarehouseIsNotAsked() {
        client.close();
        client = clientFor(SignedInWarehouseCompany::current);

        assertThatThrownBy(() -> client.me()).isExactlyInstanceOf(BusinessException.class)
                .hasMessage("Sign in to use the feed warehouse");
        assertThat(warehouse.calls).isEmpty();
    }

    @Test
    void everyCallPassesOnItsValuesAndItsAnswer() {
        BigDecimal kg = new BigDecimal("1.500");
        WarehouseApi.DrawResult drawn = new WarehouseApi.DrawResult(List.of());
        WarehouseApi.ReturnResult returned = new WarehouseApi.ReturnResult("i1", kg, kg);
        WarehouseApi.Access access = access();
        WarehouseApi.AccessChange change = new WarehouseApi.AccessChange("ch1", "ac1", List.of(), kg, null,
                "PENDING", null, null);
        WarehouseApi.AccessChangeRequest changeRequest = new WarehouseApi.AccessChangeRequest(List.of("Grower"), kg,
                LocalDate.of(2027, 3, 31));
        List<WarehouseApi.Availability> available = List.of(new WarehouseApi.Availability("Grower", kg));
        Map<String, Object> answers = Map.ofEntries(Map.entry("me", "ACTIVE"),
                Map.entry("requestEnrolment", "REQUESTED"), Map.entry("availability", available),
                Map.entry("requestAccess", access), Map.entry("changeAccess", change),
                Map.entry("myAccesses", List.of(access)), Map.entry("collectToken", "token"),
                Map.entry("draw", drawn), Map.entry("returnFeed", returned), Map.entry("systemCancelDraw", drawn),
                Map.entry("systemReturn", returned), Map.entry("systemCloseAccess", access));
        warehouse.answer = call -> answers.get(call.method());

        assertThat(client.me()).isEqualTo("ACTIVE");
        assertThat(client.requestEnrolment("Name")).isEqualTo("REQUESTED");
        assertThat(client.availability()).isEqualTo(available);
        assertThat(client.requestAccess("k1", "{ \"a\":1}")).isEqualTo(access);
        assertThat(client.changeAccess("k2", "ac1", changeRequest)).isEqualTo(change);
        assertThat(client.myAccesses()).containsExactly(access);
        assertThat(client.collectToken("ac1")).isEqualTo("token");
        assertThat(client.draw("k3", "token", "{ \"b\":1.0}")).isEqualTo(drawn);
        assertThat(client.returnFeed("k4", "i1", kg)).isEqualTo(returned);
        assertThat(client.systemCancelDraw("c2", "k5")).isEqualTo(drawn);
        assertThat(client.systemReturn("k6", "c2", "i1", kg)).isEqualTo(returned);
        assertThat(client.systemCloseAccess("c2", "ac1")).isEqualTo(access);

        assertThat(warehouse.calls).containsExactly(
                Call.of("me", COMPANY),
                Call.of("requestEnrolment", COMPANY, "Name"),
                Call.of("availability", COMPANY),
                Call.of("requestAccess", COMPANY, "k1", "{ \"a\":1}"),
                Call.of("changeAccess", COMPANY, "k2", "ac1", changeRequest),
                Call.of("myAccesses", COMPANY),
                Call.of("collectToken", COMPANY, "ac1"),
                Call.of("draw", COMPANY, "k3", "token", "{ \"b\":1.0}"),
                Call.of("returnFeed", COMPANY, "k4", "i1", kg),
                Call.of("systemCancelDraw", "c2", "k5"),
                Call.of("systemReturn", "k6", "c2", "i1", kg),
                Call.of("systemCloseAccess", "c2", "ac1"));
    }

    // ---- The threads ----

    @Test
    void theWarehouseRunsOnDaemonThreads() {
        AtomicReference<Thread> seen = new AtomicReference<>();
        warehouse.answer = call -> {
            seen.set(Thread.currentThread());
            return "ACTIVE";
        };

        client.me();

        assertThat(seen.get().isDaemon()).isTrue();
        assertThat(seen.get().getName()).startsWith("warehouse-direct-");
    }

    /** In the api's jar the classes are not in the system's class loader. Here the client gets a loader of its own. */
    @Test
    void theThreadsFindTheApplicationsClasses() throws Exception {
        AtomicReference<ClassLoader> seen = new AtomicReference<>();
        warehouse.answer = call -> {
            seen.set(Thread.currentThread().getContextClassLoader());
            return "ACTIVE";
        };
        ClassLoader inTheJar = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (!name.equals(DirectWarehouseClient.class.getName())
                        && !name.startsWith(DirectWarehouseClient.class.getName() + "$")) {
                    return super.loadClass(name, resolve);
                }
                Class<?> loaded = findLoadedClass(name);
                if (loaded != null) {
                    return loaded;
                }
                try (InputStream file = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                    byte[] bytes = file.readAllBytes();
                    return defineClass(name, bytes, 0, bytes.length);
                } catch (IOException e) {
                    throw new ClassNotFoundException(name, e);
                }
            }
        };
        Supplier<WarehouseCompany> company = () -> COMPANY;

        try (AutoCloseable loaded = (AutoCloseable) inTheJar.loadClass(DirectWarehouseClient.class.getName())
                .getConstructor(FeedWarehouse.class, WarehouseProperties.class, Supplier.class)
                .newInstance(warehouse, properties, company)) {
            ((WarehouseClient) loaded).me();
        }

        assertThat(seen.get()).isSameAs(inTheJar);
    }

    /** What a call that broke left on its thread would make the warehouse refuse every later call there. */
    @Test
    void aThreadIsNotUsedAgainAfterAnUnexpectedFailure() {
        properties.setMaxAttempts(1);
        Set<Thread> broken = ConcurrentHashMap.newKeySet();
        warehouse.answer = call -> {
            broken.add(Thread.currentThread());
            TransactionSynchronizationManager.setActualTransactionActive(true);
            throw new IllegalStateException("broken");
        };
        for (int i = 0; i < THREADS; i++) {
            assertThatThrownBy(() -> client.me()).isInstanceOf(WarehouseUnavailableException.class);
        }
        List<Boolean> dirty = new CopyOnWriteArrayList<>();
        warehouse.answer = call -> {
            dirty.add(broken.contains(Thread.currentThread())
                    || TransactionSynchronizationManager.isActualTransactionActive());
            return "ACTIVE";
        };

        for (int i = 0; i < 2 * THREADS; i++) {
            client.me();
        }

        assertThat(dirty).hasSize(2 * THREADS).containsOnly(false);
    }

    // ---- How a failure looks to farm ----

    @Test
    void aRefusalKeepsItsStatus() {
        warehouse.answer = failing(() -> new FeedWarehouseRefusal(422, "x"));

        assertThatThrownBy(() -> client.draw("k", "t", "{}"))
                .isInstanceOfSatisfying(WarehouseRefusalException.class,
                        refusal -> assertThat(refusal.getStatus()).isEqualTo(422))
                .hasMessage("x");
        assertThat(warehouse.calls).hasSize(1);
    }

    @Test
    void anyOtherFailureIsUnavailable() {
        properties.setMaxAttempts(3);
        warehouse.answer = failing(() -> new IllegalStateException("broken"));

        assertThatThrownBy(() -> client.me()).isInstanceOf(WarehouseUnavailableException.class)
                .hasMessage(WarehouseUnavailableException.MESSAGE);
        assertThat(warehouse.calls).hasSize(3);
    }

    @Test
    void anErrorIsUnavailableToo() {
        warehouse.answer = call -> {
            throw new StackOverflowError();
        };

        assertThatThrownBy(() -> client.me()).isInstanceOf(WarehouseUnavailableException.class);
    }

    @Test
    void aSecondTryCanSucceed() {
        AtomicInteger tries = new AtomicInteger();
        warehouse.answer = call -> {
            if (tries.incrementAndGet() == 1) {
                throw new IllegalStateException("broken");
            }
            return "ACTIVE";
        };

        assertThat(client.me()).isEqualTo("ACTIVE");
    }

    @Test
    void collectingATokenIsNeverRepeated() {
        properties.setMaxAttempts(3);
        warehouse.answer = failing(() -> new IllegalStateException("broken"));

        assertThatThrownBy(() -> client.collectToken("ac1")).isInstanceOf(WarehouseUnavailableException.class);
        assertThat(warehouse.calls).hasSize(1);
    }

    static Stream<Arguments> failures() {
        return Stream.of(400, 401, 403, 404, 409, 422, 429, 500, 503)
                .flatMap(status -> Stream.of("Not now", "", " ", null).map(message -> Arguments.of(status, message)));
    }

    /** The same answer of the warehouse over both clients: farm keeps or drops a draw by what it sees here. */
    @ParameterizedTest
    @MethodSource("failures")
    void aFailureLooksAsOverRest(int status, String message) {
        AtomicInteger restTries = new AtomicInteger();
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        server.expect(ExpectedCount.manyTimes(), requestTo("http://sso.test/token")).andRespond(withSuccess(
                "{\"access_token\":\"jwt\",\"expires_in\":300}", MediaType.APPLICATION_JSON));
        String body = JsonMapper.builder().build()
                .writeValueAsString(message == null ? Map.of() : Map.of("message", message));
        server.expect(ExpectedCount.manyTimes(), requestTo("http://warehouse.test/api/me")).andRespond(request -> {
            restTries.incrementAndGet();
            return withStatus(HttpStatusCode.valueOf(status)).contentType(MediaType.APPLICATION_JSON).body(body)
                    .createResponse(request);
        });
        WarehouseProperties rest = new WarehouseProperties();
        rest.setUrl("http://warehouse.test");
        rest.setRetryBackoff(Duration.ofMillis(1));
        rest.getSystem().setTokenUri("http://sso.test/token");
        rest.getSystem().setClientId("id");
        rest.getSystem().setClientSecret("secret");
        warehouse.answer = failing(() -> new FeedWarehouseRefusal(status, message));

        Throwable overRest = catchThrowable(() -> new RestWarehouseClient(rest, builder, () -> COMPANY).me());
        Throwable direct = catchThrowable(() -> client.me());

        assertThat(direct).isExactlyInstanceOf(overRest.getClass()).hasMessage(overRest.getMessage());
        if (overRest instanceof WarehouseRefusalException refusal) {
            assertThat(((WarehouseRefusalException) direct).getStatus()).isEqualTo(refusal.getStatus());
        }
        assertThat(warehouse.calls).hasSize(restTries.get());
    }

    @Test
    void noAnswerAtAllIsUnavailable() {
        warehouse.answer = call -> null;

        assertThatThrownBy(() -> client.systemCloseAccess("c1", "ac1"))
                .isInstanceOf(WarehouseUnavailableException.class);
    }

    @Test
    void theFeedTokenIsNeverLogged() {
        StringWriter written = new StringWriter();
        Appender appender = WriterAppender.createAppender(PatternLayout.newBuilder().withPattern("%m%n%ex").build(),
                null, written, "written", false, true);
        appender.start();
        Logger logger = (Logger) LogManager.getLogger(WarehouseClient.class);
        Level before = logger.getLevel();
        logger.addAppender(appender);
        logger.setLevel(Level.ALL);
        warehouse.answer = failing(() -> new IllegalStateException("cannot use feed-secret"));
        try {
            assertThatThrownBy(() -> client.draw("k", "feed-secret", "{}"))
                    .isInstanceOf(WarehouseUnavailableException.class);
        } finally {
            logger.setLevel(before);
            logger.removeAppender(appender);
        }

        assertThat(written.toString()).contains("IllegalStateException").doesNotContain("feed-secret");
    }

    // ---- Giving up ----

    @Test
    void aSlowWarehouseIsGivenUpAfterTheReadTimeout() {
        // So that only the read timeout can end a call
        properties.setConnectTimeout(Duration.ofHours(1));
        properties.setMaxAttempts(1);
        warehouse.answer = call -> waitUntilReleased();

        // The longer one is past the limit for the short one, so no fixed timeout passes both
        Duration limit = Duration.ofSeconds(5);
        Duration longer = Duration.ofSeconds(6);
        assertThat(timeToGiveUp(SHORT)).isBetween(SHORT, limit);
        assertThat(timeToGiveUp(longer)).isGreaterThanOrEqualTo(longer);
        // The warehouse does not answer before the test ends
        assertThat(released.getCount()).isEqualTo(1);
    }

    private Duration timeToGiveUp(Duration readTimeout) {
        properties.setReadTimeout(readTimeout);
        long start = System.nanoTime();
        assertThatThrownBy(() -> client.me()).isInstanceOf(WarehouseUnavailableException.class);
        return Duration.ofNanos(System.nanoTime() - start);
    }

    @Test
    void aCallThatHasStartedFinishesAfterItIsGivenUp() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CompletableFuture<Object> end = new CompletableFuture<>();
        warehouse.answer = call -> {
            started.countDown();
            Object answer = waitUntilReleased();
            end.complete(answer);
            return answer;
        };
        properties.setMaxAttempts(1);
        properties.setReadTimeout(SHORT);
        giveUpCallsUntil(() -> started.getCount() == 0);

        released.countDown();

        assertThat(end.get()).isEqualTo("RELEASED");
    }

    @Test
    void aCallStillWaitingWhenGivenUpNeverRuns() {
        keepAllThreadsBusy();
        properties.setReadTimeout(SHORT);
        properties.setMaxAttempts(3);

        assertThatThrownBy(() -> client.draw("late", "t", "{}")).isInstanceOf(WarehouseUnavailableException.class);

        assertThatTheLateCallNeverRuns();
    }

    /** Otherwise calls that will never run pile up while the warehouse hangs. */
    @Test
    void aCallGivenUpDoesNotStayInTheQueue() {
        keepAllThreadsBusy();

        assertThatThrownBy(() -> client.draw("late", "t", "{}")).isInstanceOf(WarehouseUnavailableException.class);

        assertThat(client.waitingCalls()).isZero();
    }

    @Test
    void anInterruptedCallerGivesUpAtOnceAndStaysInterrupted() {
        keepAllThreadsBusy();
        properties.setReadTimeout(Duration.ofHours(1));
        properties.setMaxAttempts(3);
        properties.setRetryBackoff(Duration.ofHours(1));

        Thread.currentThread().interrupt();
        Throwable thrown = catchThrowable(() -> client.draw("late", "t", "{}"));

        assertThat(Thread.interrupted()).isTrue();
        assertThat(thrown).isInstanceOf(WarehouseUnavailableException.class);
        properties.setReadTimeout(Duration.ofSeconds(60));
        assertThatTheLateCallNeverRuns();
    }

    // ---- Closing ----

    @Test
    void closingWaitsForRunningCalls() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        warehouse.answer = call -> {
            started.countDown();
            return waitUntilReleased();
        };
        CompletableFuture<String> running = CompletableFuture.supplyAsync(client::me);
        started.await();
        Thread closing = Thread.ofPlatform().daemon().start(client::close);
        await(() -> closing.getState() == Thread.State.TIMED_WAITING || !closing.isAlive());
        assertThat(closing.isAlive()).isTrue();

        released.countDown();

        closing.join();
        assertThat(running.get()).isEqualTo("RELEASED");
    }

    @Test
    void closingGivesUpAfterTheReadTimeoutAndDropsWhatStillWaits() throws Exception {
        keepAllThreadsBusy();
        properties.setReadTimeout(Duration.ofHours(1));
        CompletableFuture<Throwable> waiting = new CompletableFuture<>();
        Thread caller = Thread.ofPlatform().daemon()
                .start(() -> waiting.complete(catchThrowable(() -> client.draw("late", "t", "{}"))));
        await(() -> caller.getState() == Thread.State.TIMED_WAITING);
        properties.setReadTimeout(SHORT);

        client.close();

        assertThat(waiting.get()).isInstanceOf(WarehouseUnavailableException.class);
        assertThatTheLateCallNeverRuns();
    }

    @Test
    void aCallAfterClosingIsUnavailable() {
        client.close();

        assertThatThrownBy(() -> client.me()).isInstanceOf(WarehouseUnavailableException.class);
        assertThat(warehouse.calls).isEmpty();
    }

    // ---- Helpers ----

    private static Function<Call, Object> failing(Supplier<RuntimeException> failure) {
        return call -> {
            throw failure.get();
        };
    }

    private Object waitUntilReleased() {
        try {
            released.await();
            return "RELEASED";
        } catch (InterruptedException e) {
            return "INTERRUPTED";
        }
    }

    /** Leaves every thread with a call that ends only when {@link #released}, and no call waiting. */
    private void keepAllThreadsBusy() {
        AtomicInteger busy = new AtomicInteger();
        warehouse.answer = call -> {
            busy.incrementAndGet();
            return waitUntilReleased();
        };
        properties.setMaxAttempts(1);
        properties.setReadTimeout(SHORT);
        giveUpCallsUntil(() -> busy.get() == THREADS);
    }

    /** A call given up before it started does not count, so a slow machine only takes longer. */
    private void giveUpCallsUntil(BooleanSupplier condition) {
        while (!condition.getAsBoolean()) {
            assertThatThrownBy(() -> client.me()).isInstanceOf(WarehouseUnavailableException.class);
            assertThat(Thread.currentThread().isInterrupted()).as("test timed out").isFalse();
        }
    }

    /** Lets the threads go on. Closing then waits for all they have to do. */
    private void assertThatTheLateCallNeverRuns() {
        properties.setReadTimeout(Duration.ofSeconds(60));
        released.countDown();
        client.close();
        assertThat(warehouse.calls).hasSize(THREADS).allMatch(call -> Objects.equals(call.method(), "me"));
    }

    private static void await(BooleanSupplier condition) {
        while (!condition.getAsBoolean()) {
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                throw new IllegalStateException("Not reached in time", e);
            }
        }
    }

    private static void signIn() {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject("u1")
                .claim("tenant_name", "Branch").claim("parent_tenant_name", "Parent").build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    private static WarehouseApi.Access access() {
        return new WarehouseApi.Access("ac1", "c1", "Company", "a1", "b1", "Batch", List.of(), List.of(),
                BigDecimal.ONE, null, null, List.of(), BigDecimal.ONE, null, null, "PENDING", false, false, null,
                null, null, true, true, null);
    }
}
