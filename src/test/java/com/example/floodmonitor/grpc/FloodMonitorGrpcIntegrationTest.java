package com.example.floodmonitor.grpc;

import com.example.floodmonitor.grpc.error.ExceptionHandlingInterceptor;
import com.example.floodmonitor.grpc.mapper.ProtoMapper;
import com.example.floodmonitor.grpc.subscription.MeasurementSubscriptionManager;
import com.example.floodmonitor.grpc.v1.FloodMonitorServiceGrpc;
import com.example.floodmonitor.grpc.v1.GetLatestMeasurementRequest;
import com.example.floodmonitor.grpc.v1.GetStationRequest;
import com.example.floodmonitor.grpc.v1.ListAlertsRequest;
import com.example.floodmonitor.grpc.v1.ListMeasurementsRequest;
import com.example.floodmonitor.grpc.v1.ListMeasurementsResponse;
import com.example.floodmonitor.grpc.v1.ListStationsRequest;
import com.example.floodmonitor.grpc.v1.Station;
import com.example.floodmonitor.grpc.v1.SubscribeMeasurementsRequest;
import com.example.floodmonitor.model.Measurement;
import com.example.floodmonitor.model.StationStatus;
import com.example.floodmonitor.model.WarningLevel;
import com.example.floodmonitor.repository.InMemoryMeasurementRepository;
import com.example.floodmonitor.repository.InMemoryStationRepository;
import com.example.floodmonitor.service.MeasurementSimulator;
import com.example.floodmonitor.service.SimulationService;
import com.example.floodmonitor.service.StationService;
import com.example.floodmonitor.service.WarningLevelCalculator;
import com.example.floodmonitor.support.MutableClock;
import com.example.floodmonitor.support.TestData;
import io.grpc.Context;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.ClientCallStreamObserver;
import io.grpc.stub.ClientResponseObserver;
import io.grpc.stub.MetadataUtils;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static com.example.floodmonitor.grpc.v1.WarningLevel.WARNING_LEVEL_CRITICAL;
import static com.example.floodmonitor.grpc.v1.WarningLevel.WARNING_LEVEL_NORMAL;
import static com.example.floodmonitor.grpc.v1.WarningLevel.WARNING_LEVEL_UNKNOWN;
import static com.example.floodmonitor.grpc.v1.WarningLevel.WARNING_LEVEL_WARNING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Integrationstests über die generierten Stubs mit In-Process-Server und -Channel.
 * Fachlogik, Repositories und Simulation sind echt; Uhr und Messwerte sind steuerbar.
 *
 * Testdaten: ST-A (Donau, aktiv), ST-B (Donau, inaktiv), ST-C (Mur, aktiv).
 * Schwellen jeder Station: normal 300, warning 450, critical 550 cm.
 */
class FloodMonitorGrpcIntegrationTest {

    static final Instant T0 = Instant.parse("2026-12-12T10:00:00Z");
    static final Metadata.Key<String> DELAY_HEADER = Metadata.Key.of("x-test-delay-ms", Metadata.ASCII_STRING_MARSHALLER);

    MutableClock clock;
    InMemoryStationRepository stationRepo;
    InMemoryMeasurementRepository measurementRepo;
    WarningLevelCalculator calculator;
    SimulationService simulation;
    MeasurementSubscriptionManager subscriptions;
    Server server;
    ManagedChannel channel;
    FloodMonitorServiceGrpc.FloodMonitorServiceBlockingStub blocking;
    FloodMonitorServiceGrpc.FloodMonitorServiceStub async;

    @BeforeEach
    void setUp() throws Exception {
        setUp(MeasurementSubscriptionManager.DEFAULT_QUEUE_CAPACITY);
    }

    void setUp(int queueCapacity) throws Exception {
        clock = new MutableClock(T0);
        stationRepo = new InMemoryStationRepository();
        stationRepo.save(TestData.station("ST-A", "Donau", true));
        stationRepo.save(TestData.station("ST-B", "Donau", false));
        stationRepo.save(TestData.station("ST-C", "Mur", true));
        measurementRepo = new InMemoryMeasurementRepository(10_000);
        calculator = new WarningLevelCalculator(clock, Duration.ofSeconds(30));
        simulation = new SimulationService(stationRepo, measurementRepo,
                new MeasurementSimulator(new Random(42), calculator), clock, false);
        StationService stationService = new StationService(stationRepo, measurementRepo, calculator);
        subscriptions = new MeasurementSubscriptionManager(queueCapacity);
        simulation.addListener(subscriptions);

        String name = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(name)
                .addService(ServerInterceptors.intercept(
                        new FloodMonitorGrpcService(stationService, subscriptions),
                        new ExceptionHandlingInterceptor(),
                        new DelayInterceptor()))
                .build().start();
        channel = InProcessChannelBuilder.forName(name).build();
        blocking = FloodMonitorServiceGrpc.newBlockingStub(channel).withDeadlineAfter(5, TimeUnit.SECONDS);
        async = FloodMonitorServiceGrpc.newStub(channel);
    }

    @AfterEach
    void tearDown() throws Exception {
        if (channel != null) {
            channel.shutdownNow().awaitTermination(2, TimeUnit.SECONDS);
            channel = null;
        }
        if (server != null) {
            subscriptions.close();
            server.shutdownNow().awaitTermination(2, TimeUnit.SECONDS);
            server = null;
        }
    }

    // ------------------------------------------------------------------ Hilfen

    /** Speichert eine Messung mit serverseitig berechneter Warnstufe. */
    Measurement store(String stationId, Instant ts, double waterLevel) {
        var station = stationRepo.findById(stationId).orElseThrow();
        return simulation.storeAndPublish(new Measurement(stationId, ts, waterLevel, 900.5, 2.5, 7.25, 80,
                StationStatus.ONLINE, calculator.calculate(station, waterLevel)));
    }

    static Status.Code codeOf(Runnable call) {
        try {
            call.run();
        } catch (StatusRuntimeException e) {
            return e.getStatus().getCode();
        }
        return Status.Code.OK;
    }

    static void await(BooleanSupplier condition) throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > end) {
                throw new AssertionError("condition not met within 5 s");
            }
            Thread.sleep(10);
        }
    }

    /** Sammelt Stream-Nachrichten und das Endergebnis. */
    static class Collector implements StreamObserver<com.example.floodmonitor.grpc.v1.Measurement> {
        final List<com.example.floodmonitor.grpc.v1.Measurement> received = new CopyOnWriteArrayList<>();
        final AtomicReference<Status> terminal = new AtomicReference<>();
        final CountDownLatch done = new CountDownLatch(1);

        @Override public void onNext(com.example.floodmonitor.grpc.v1.Measurement m) { received.add(m); }
        @Override public void onError(Throwable t) { terminal.set(Status.fromThrowable(t)); done.countDown(); }
        @Override public void onCompleted() { terminal.set(Status.OK); done.countDown(); }
    }

    /** Test-Interceptor: verzögert einen Aufruf, wenn der Header x-test-delay-ms gesetzt ist. */
    static class DelayInterceptor implements ServerInterceptor {
        @Override
        public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> call, Metadata headers,
                                                          ServerCallHandler<Q, R> next) {
            String delay = headers.get(DELAY_HEADER);
            if (delay != null) {
                try {
                    Thread.sleep(Long.parseLong(delay));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return next.startCall(call, headers);
        }
    }

    // ------------------------------------------------------------------ Stationen

    @Test
    void listsAllStations() {
        var response = blocking.listStations(ListStationsRequest.getDefaultInstance());
        assertThat(response.getStationsList()).extracting(Station::getId)
                .containsExactlyInAnyOrder("ST-A", "ST-B", "ST-C");
    }

    @Test
    void getsExistingStation() {
        Station s = blocking.getStation(GetStationRequest.newBuilder().setStationId("ST-A").build());
        assertThat(s.getName()).isEqualTo("Station ST-A");
        assertThat(s.getRiver()).isEqualTo("Donau");
        assertThat(s.getWarningWaterLevel()).isEqualTo(450);
        assertThat(s.getCriticalWaterLevel()).isEqualTo(550);
        assertThat(s.getIsActive()).isTrue();
        assertThat(s.getLocation().getLatitude()).isEqualTo(48.0);
        assertThat(s.getCurrentWarningLevel()).isEqualTo(WARNING_LEVEL_UNKNOWN); // noch keine Messung
    }

    @Test
    void unknownStationReturnsNotFound() {
        assertThat(codeOf(() -> blocking.getStation(GetStationRequest.newBuilder().setStationId("NOPE").build())))
                .isEqualTo(Status.Code.NOT_FOUND);
    }

    @Test
    void missingStationIdReturnsInvalidArgument() {
        assertThat(codeOf(() -> blocking.getStation(GetStationRequest.getDefaultInstance())))
                .isEqualTo(Status.Code.INVALID_ARGUMENT);
    }

    @Test
    void omittedIsActiveDiffersFromFalse() {
        var all = blocking.listStations(ListStationsRequest.getDefaultInstance());
        var inactive = blocking.listStations(ListStationsRequest.newBuilder().setIsActive(false).build());
        var active = blocking.listStations(ListStationsRequest.newBuilder().setIsActive(true).build());

        assertThat(all.getStationsCount()).isEqualTo(3);
        assertThat(inactive.getStationsList()).extracting(Station::getId).containsExactly("ST-B");
        assertThat(active.getStationsList()).extracting(Station::getId).containsExactlyInAnyOrder("ST-A", "ST-C");
    }

    @Test
    void filtersStationsByRiverAndWarningLevel() {
        store("ST-A", T0, 500);   // WARNING
        store("ST-C", T0, 100);   // NORMAL
        var donau = blocking.listStations(ListStationsRequest.newBuilder().setRiver("donau").build());
        assertThat(donau.getStationsList()).extracting(Station::getId).containsExactlyInAnyOrder("ST-A", "ST-B");

        var warning = blocking.listStations(ListStationsRequest.newBuilder().setWarningLevel(WARNING_LEVEL_WARNING).build());
        assertThat(warning.getStationsList()).extracting(Station::getId).containsExactly("ST-A");

        var unknown = blocking.listStations(ListStationsRequest.newBuilder().setWarningLevel(WARNING_LEVEL_UNKNOWN).build());
        assertThat(unknown.getStationsList()).extracting(Station::getId).containsExactly("ST-B");
    }

    @Test
    void unrecognizedEnumValueReturnsInvalidArgument() {
        assertThat(codeOf(() -> blocking.listStations(ListStationsRequest.newBuilder().setWarningLevelValue(99).build())))
                .isEqualTo(Status.Code.INVALID_ARGUMENT);
    }

    // ------------------------------------------------------------------ Warnstufen

    @ParameterizedTest(name = "{0} cm -> {1}")
    @CsvSource({
            "0, WARNING_LEVEL_NORMAL",
            "449.99, WARNING_LEVEL_NORMAL",
            "450, WARNING_LEVEL_WARNING",
            "549.99, WARNING_LEVEL_WARNING",
            "550, WARNING_LEVEL_CRITICAL",
            "900, WARNING_LEVEL_CRITICAL"
    })
    void calculatesWarningLevelsIncludingBoundaries(double waterLevel,
                                                    com.example.floodmonitor.grpc.v1.WarningLevel expected) {
        store("ST-A", T0, waterLevel);
        var latest = blocking.getLatestMeasurement(GetLatestMeasurementRequest.newBuilder().setStationId("ST-A").build());
        var station = blocking.getStation(GetStationRequest.newBuilder().setStationId("ST-A").build());
        assertThat(latest.getWarningLevel()).isEqualTo(expected);
        assertThat(station.getCurrentWarningLevel()).isEqualTo(expected);
    }

    @Test
    void outdatedMeasurementGivesUnknownAndNoAlert() {
        store("ST-A", T0, 600); // CRITICAL
        assertThat(blocking.listAlerts(ListAlertsRequest.getDefaultInstance()).getAlertsCount()).isEqualTo(1);

        clock.advance(Duration.ofSeconds(31)); // max-age 30 s überschritten
        var station = blocking.getStation(GetStationRequest.newBuilder().setStationId("ST-A").build());
        assertThat(station.getCurrentWarningLevel()).isEqualTo(WARNING_LEVEL_UNKNOWN);
        assertThat(blocking.listAlerts(ListAlertsRequest.getDefaultInstance()).getAlertsCount()).isZero();
    }

    // ------------------------------------------------------------------ Messungen

    @Test
    void getsLatestMeasurement() {
        store("ST-A", T0, 310);
        store("ST-A", T0.plusSeconds(10), 320);
        var latest = blocking.getLatestMeasurement(GetLatestMeasurementRequest.newBuilder().setStationId("ST-A").build());
        assertThat(latest.getWaterLevel()).isEqualTo(320);
        assertThat(ProtoMapper.toInstant(latest.getTimestamp())).isEqualTo(T0.plusSeconds(10));
    }

    @Test
    void latestMeasurementNotFoundWhenNoneExists() {
        assertThat(codeOf(() -> blocking.getLatestMeasurement(
                GetLatestMeasurementRequest.newBuilder().setStationId("ST-A").build())))
                .isEqualTo(Status.Code.NOT_FOUND);
    }

    @Test
    void filtersMeasurementsByPeriod() {
        for (int i = 0; i < 6; i++) {
            store("ST-A", T0.plusSeconds(i * 10L), 300 + i);
        }
        ListMeasurementsResponse r = blocking.listMeasurements(ListMeasurementsRequest.newBuilder()
                .setStationId("ST-A")
                .setFrom(ProtoMapper.toProto(T0.plusSeconds(10)))
                .setTo(ProtoMapper.toProto(T0.plusSeconds(30)))
                .build());
        assertThat(r.getMeasurementsList())
                .extracting(m -> ProtoMapper.toInstant(m.getTimestamp()))
                .containsExactly(T0.plusSeconds(30), T0.plusSeconds(20), T0.plusSeconds(10)); // inklusiv, neueste zuerst
    }

    @Test
    void filtersMeasurementsByWarningLevel() {
        store("ST-A", T0, 300);
        store("ST-A", T0.plusSeconds(10), 460);
        store("ST-A", T0.plusSeconds(20), 560);
        var r = blocking.listMeasurements(ListMeasurementsRequest.newBuilder()
                .setStationId("ST-A").setWarningLevel(WARNING_LEVEL_WARNING).build());
        assertThat(r.getMeasurementsList()).extracting(m -> m.getWaterLevel()).containsExactly(460.0);
    }

    @Test
    void rejectsFromAfterTo() {
        assertThat(codeOf(() -> blocking.listMeasurements(ListMeasurementsRequest.newBuilder()
                .setStationId("ST-A")
                .setFrom(ProtoMapper.toProto(T0.plusSeconds(60)))
                .setTo(ProtoMapper.toProto(T0))
                .build())))
                .isEqualTo(Status.Code.INVALID_ARGUMENT);
    }

    @Test
    void appliesDefaultLimitAndRejectsOutOfRange() {
        for (int i = 0; i < 150; i++) {
            store("ST-A", T0.plusSeconds(i), 300);
        }
        var base = ListMeasurementsRequest.newBuilder().setStationId("ST-A");
        assertThat(blocking.listMeasurements(base.build()).getMeasurementsCount()).isEqualTo(100);
        assertThat(blocking.listMeasurements(base.clone().setLimit(1).build()).getMeasurementsCount()).isEqualTo(1);
        assertThat(blocking.listMeasurements(base.clone().setLimit(1000).build()).getMeasurementsCount()).isEqualTo(150);

        assertThat(codeOf(() -> blocking.listMeasurements(base.clone().setLimit(0).build())))
                .isEqualTo(Status.Code.INVALID_ARGUMENT);
        assertThat(codeOf(() -> blocking.listMeasurements(base.clone().setLimit(1001).build())))
                .isEqualTo(Status.Code.INVALID_ARGUMENT);
        assertThat(codeOf(() -> blocking.listMeasurements(base.clone().setLimit(-5).build())))
                .isEqualTo(Status.Code.INVALID_ARGUMENT);
    }

    @Test
    void returnsEmptyListWhenNothingMatches() {
        store("ST-A", T0, 300);
        var r = blocking.listMeasurements(ListMeasurementsRequest.newBuilder()
                .setStationId("ST-A")
                .setFrom(ProtoMapper.toProto(T0.plusSeconds(3600)))
                .build());
        assertThat(r.getMeasurementsList()).isEmpty();
        var none = blocking.listMeasurements(ListMeasurementsRequest.newBuilder().setStationId("ST-C").build());
        assertThat(none.getMeasurementsList()).isEmpty();
    }

    @Test
    void preservesTimestampAndEnumsOverTheWire() {
        Instant precise = Instant.parse("2026-12-12T10:15:30.123456789Z");
        var station = stationRepo.findById("ST-A").orElseThrow();
        simulation.storeAndPublish(new Measurement("ST-A", precise, 470, 900.5, 2.5, -3.5, 7,
                StationStatus.MAINTENANCE, calculator.calculate(station, 470)));
        clock.set(precise);

        var m = blocking.getLatestMeasurement(GetLatestMeasurementRequest.newBuilder().setStationId("ST-A").build());
        assertThat(ProtoMapper.toInstant(m.getTimestamp())).isEqualTo(precise);
        assertThat(m.getTimestamp().getNanos()).isEqualTo(123_456_789);
        assertThat(m.getStatus()).isEqualTo(com.example.floodmonitor.grpc.v1.StationStatus.STATION_STATUS_MAINTENANCE);
        assertThat(m.getWarningLevel()).isEqualTo(WARNING_LEVEL_WARNING);
        assertThat(m.getTemperature()).isEqualTo(-3.5);
        assertThat(m.getBatteryLevel()).isEqualTo(7);
        assertThat(m.getFlowRate()).isEqualTo(900.5);
        assertThat(m.getRainfall()).isEqualTo(2.5);
    }

    // ------------------------------------------------------------------ Alerts

    @Test
    void listsAlertsWithFilters() {
        store("ST-A", T0, 600); // CRITICAL, Donau
        store("ST-C", T0, 500); // WARNING, Mur
        var all = blocking.listAlerts(ListAlertsRequest.getDefaultInstance());
        assertThat(all.getAlertsList()).extracting(a -> a.getStation().getId()).containsExactly("ST-A", "ST-C");

        var mur = blocking.listAlerts(ListAlertsRequest.newBuilder().setRiver("Mur").build());
        assertThat(mur.getAlertsList()).extracting(a -> a.getMeasurement().getWarningLevel()).containsExactly(WARNING_LEVEL_WARNING);

        var critical = blocking.listAlerts(ListAlertsRequest.newBuilder().setWarningLevel(WARNING_LEVEL_CRITICAL).build());
        assertThat(critical.getAlertsList()).extracting(a -> a.getStation().getId()).containsExactly("ST-A");

        assertThat(codeOf(() -> blocking.listAlerts(ListAlertsRequest.newBuilder().setWarningLevel(WARNING_LEVEL_NORMAL).build())))
                .isEqualTo(Status.Code.INVALID_ARGUMENT);
    }

    // ------------------------------------------------------------------ Deadline

    @Test
    void delayedRequestExceedsDeadline() {
        Metadata headers = new Metadata();
        headers.put(DELAY_HEADER, "500");
        var slowStub = FloodMonitorServiceGrpc.newBlockingStub(channel)
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers))
                .withDeadlineAfter(100, TimeUnit.MILLISECONDS);
        assertThat(codeOf(() -> slowStub.listStations(ListStationsRequest.getDefaultInstance())))
                .isEqualTo(Status.Code.DEADLINE_EXCEEDED);
    }

    // ------------------------------------------------------------------ Streaming

    @Nested
    class Subscription {

        Collector subscribe(SubscribeMeasurementsRequest request) throws InterruptedException {
            int before = subscriptions.activeSubscriptions();
            Collector c = new Collector();
            async.subscribeMeasurements(request, c);
            await(() -> subscriptions.activeSubscriptions() == before + 1);
            return c;
        }

        @Test
        void deliversMultipleNewMeasurementsWithoutReplay() throws Exception {
            store("ST-A", T0, 301); // vor dem Abo -> darf NICHT ankommen
            Collector c = subscribe(SubscribeMeasurementsRequest.newBuilder().setStationId("ST-A").build());

            store("ST-A", T0.plusSeconds(10), 302);
            store("ST-A", T0.plusSeconds(20), 303);
            store("ST-A", T0.plusSeconds(30), 304);

            await(() -> c.received.size() == 3);
            assertThat(c.received).extracting(m -> m.getWaterLevel()).containsExactly(302.0, 303.0, 304.0);
            assertThat(c.terminal.get()).isNull(); // Stream ist noch offen
        }

        @Test
        void deliversSimulatedMeasurementsFromSharedSimulator() throws Exception {
            Collector a = subscribe(SubscribeMeasurementsRequest.newBuilder().setStationId("ST-A").build());
            Collector b = subscribe(SubscribeMeasurementsRequest.newBuilder().setStationId("ST-A").build());
            int listenersBefore = simulation.getListenerCount();

            simulation.tick();
            simulation.tick();

            await(() -> a.received.size() == 2 && b.received.size() == 2);
            assertThat(a.received).isEqualTo(b.received);       // beide sehen dieselben Messungen
            assertThat(simulation.getListenerCount()).isEqualTo(listenersBefore); // kein zusätzlicher Simulator/Listener
        }

        @Test
        void excludesOtherStationsAndWarningLevels() throws Exception {
            Collector c = subscribe(SubscribeMeasurementsRequest.newBuilder()
                    .setStationId("ST-A").setWarningLevel(WARNING_LEVEL_CRITICAL).build());

            store("ST-C", T0, 600);                 // andere Station
            store("ST-A", T0.plusSeconds(1), 300);  // NORMAL
            store("ST-A", T0.plusSeconds(2), 500);  // WARNING
            store("ST-A", T0.plusSeconds(3), 600);  // CRITICAL -> einzige passende
            store("ST-A", T0.plusSeconds(4), 610);  // CRITICAL -> passend

            await(() -> c.received.size() == 2);
            Thread.sleep(100);
            assertThat(c.received).extracting(m -> m.getWaterLevel()).containsExactly(600.0, 610.0);
            assertThat(c.received).allMatch(m -> m.getStationId().equals("ST-A"));
        }

        @Test
        void removesSubscriptionAfterClientCancellation() throws Exception {
            Collector c = new Collector();
            Context.CancellableContext ctx = Context.current().withCancellation();
            ctx.run(() -> async.subscribeMeasurements(
                    SubscribeMeasurementsRequest.newBuilder().setStationId("ST-A").build(), c));
            await(() -> subscriptions.activeSubscriptions() == 1);

            store("ST-A", T0, 300);
            await(() -> c.received.size() == 1);

            ctx.cancel(null);
            await(() -> subscriptions.activeSubscriptions() == 0);
            assertThat(c.done.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(c.terminal.get().getCode()).isEqualTo(Status.Code.CANCELLED);

            store("ST-A", T0.plusSeconds(10), 301); // darf niemanden mehr erreichen
            assertThat(c.received).hasSize(1);
        }

        @Test
        void removesSubscriptionWhenDeadlineExpires() throws Exception {
            Collector c = new Collector();
            async.withDeadlineAfter(200, TimeUnit.MILLISECONDS).subscribeMeasurements(
                    SubscribeMeasurementsRequest.newBuilder().setStationId("ST-A").build(), c);
            assertThat(c.done.await(3, TimeUnit.SECONDS)).isTrue();
            assertThat(c.terminal.get().getCode()).isEqualTo(Status.Code.DEADLINE_EXCEEDED);
            await(() -> subscriptions.activeSubscriptions() == 0);
        }

        @Test
        void validatesRequestBeforeStreaming() throws Exception {
            Collector unknown = new Collector();
            async.subscribeMeasurements(SubscribeMeasurementsRequest.newBuilder().setStationId("NOPE").build(), unknown);
            Collector missing = new Collector();
            async.subscribeMeasurements(SubscribeMeasurementsRequest.getDefaultInstance(), missing);

            assertThat(unknown.done.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(missing.done.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(unknown.terminal.get().getCode()).isEqualTo(Status.Code.NOT_FOUND);
            assertThat(missing.terminal.get().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT);
            assertThat(subscriptions.activeSubscriptions()).isZero();
        }
    }

    @Test
    void slowClientIsTerminatedWithResourceExhausted() throws Exception {
        tearDown();
        setUp(3); // Warteschlange mit 3 Plätzen

        Collector c = new Collector();
        // Client fordert keine Nachrichten an (simuliert einen Client, der nicht mitliest)
        async.subscribeMeasurements(SubscribeMeasurementsRequest.newBuilder().setStationId("ST-A").build(),
                new ClientResponseObserver<SubscribeMeasurementsRequest, com.example.floodmonitor.grpc.v1.Measurement>() {
                    @Override
                    public void beforeStart(ClientCallStreamObserver<SubscribeMeasurementsRequest> requestStream) {
                        requestStream.disableAutoRequestWithInitial(0);
                    }
                    @Override public void onNext(com.example.floodmonitor.grpc.v1.Measurement value) { c.onNext(value); }
                    @Override public void onError(Throwable t) { c.onError(t); }
                    @Override public void onCompleted() { c.onCompleted(); }
                });
        await(() -> subscriptions.activeSubscriptions() == 1);

        for (int i = 0; i < 10; i++) {
            store("ST-A", T0.plusSeconds(i), 300 + i);
        }

        assertThat(c.done.await(3, TimeUnit.SECONDS)).isTrue();
        assertThat(c.terminal.get().getCode()).isEqualTo(Status.Code.RESOURCE_EXHAUSTED);
        await(() -> subscriptions.activeSubscriptions() == 0);
    }
}
