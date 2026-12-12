package com.example.floodmonitor.grpc;

import com.example.floodmonitor.grpc.mapper.ProtoMapper;
import com.example.floodmonitor.grpc.subscription.MeasurementSubscriptionManager;
import com.example.floodmonitor.grpc.v1.Alert;
import com.example.floodmonitor.grpc.v1.FloodMonitorServiceGrpc;
import com.example.floodmonitor.grpc.v1.GetLatestMeasurementRequest;
import com.example.floodmonitor.grpc.v1.GetStationRequest;
import com.example.floodmonitor.grpc.v1.ListAlertsRequest;
import com.example.floodmonitor.grpc.v1.ListAlertsResponse;
import com.example.floodmonitor.grpc.v1.ListMeasurementsRequest;
import com.example.floodmonitor.grpc.v1.ListMeasurementsResponse;
import com.example.floodmonitor.grpc.v1.ListStationsRequest;
import com.example.floodmonitor.grpc.v1.ListStationsResponse;
import com.example.floodmonitor.grpc.v1.Measurement;
import com.example.floodmonitor.grpc.v1.Station;
import com.example.floodmonitor.grpc.v1.SubscribeMeasurementsRequest;
import com.example.floodmonitor.model.WarningLevel;
import com.example.floodmonitor.service.MeasurementQuery;
import com.example.floodmonitor.service.StationService;
import io.grpc.stub.ServerCallStreamObserver;
import io.grpc.stub.StreamObserver;

import java.time.Instant;

/**
 * gRPC-Implementierung. Enthält KEINE Fachlogik: übersetzt nur Proto -> Domäne,
 * ruft den {@link StationService} auf und übersetzt das Ergebnis zurück.
 * Fachfehler (Exceptions) werden vom ExceptionHandlingInterceptor in
 * gRPC-Statuscodes umgewandelt.
 */
public class FloodMonitorGrpcService extends FloodMonitorServiceGrpc.FloodMonitorServiceImplBase {

    private final StationService stationService;
    private final MeasurementSubscriptionManager subscriptions;

    public FloodMonitorGrpcService(StationService stationService, MeasurementSubscriptionManager subscriptions) {
        this.stationService = stationService;
        this.subscriptions = subscriptions;
    }

    @Override
    public void listStations(ListStationsRequest request, StreamObserver<ListStationsResponse> out) {
        String river = request.hasRiver() ? request.getRiver() : null;
        Boolean isActive = request.hasIsActive() ? request.getIsActive() : null; // Präsenz!
        WarningLevel level = ProtoMapper.toDomainFilter(request.getWarningLevel());

        ListStationsResponse.Builder response = ListStationsResponse.newBuilder();
        for (var station : stationService.listStations(river, isActive, level)) {
            response.addStations(toProto(station));
        }
        out.onNext(response.build());
        out.onCompleted();
    }

    @Override
    public void getStation(GetStationRequest request, StreamObserver<Station> out) {
        out.onNext(toProto(stationService.getStation(request.getStationId())));
        out.onCompleted();
    }

    @Override
    public void getLatestMeasurement(GetLatestMeasurementRequest request, StreamObserver<Measurement> out) {
        out.onNext(ProtoMapper.toProto(stationService.getLatestMeasurement(request.getStationId())));
        out.onCompleted();
    }

    @Override
    public void listMeasurements(ListMeasurementsRequest request, StreamObserver<ListMeasurementsResponse> out) {
        Instant from = request.hasFrom() ? ProtoMapper.toInstant(request.getFrom()) : null;
        Instant to = request.hasTo() ? ProtoMapper.toInstant(request.getTo()) : null;
        Integer limit = request.hasLimit() ? request.getLimit() : null;
        MeasurementQuery query = new MeasurementQuery(request.getStationId(), from, to, limit,
                ProtoMapper.toDomainFilter(request.getWarningLevel()));

        ListMeasurementsResponse.Builder response = ListMeasurementsResponse.newBuilder();
        for (var m : stationService.listMeasurements(query)) {
            response.addMeasurements(ProtoMapper.toProto(m));
        }
        out.onNext(response.build());
        out.onCompleted();
    }

    @Override
    public void listAlerts(ListAlertsRequest request, StreamObserver<ListAlertsResponse> out) {
        String river = request.hasRiver() ? request.getRiver() : null;
        WarningLevel level = ProtoMapper.toDomainFilter(request.getWarningLevel());

        ListAlertsResponse.Builder response = ListAlertsResponse.newBuilder();
        for (var m : stationService.listAlerts(river, level)) {
            var station = stationService.getStation(m.getStationId());
            response.addAlerts(Alert.newBuilder()
                    .setStation(toProto(station))
                    .setMeasurement(ProtoMapper.toProto(m)));
        }
        out.onNext(response.build());
        out.onCompleted();
    }

    @Override
    public void subscribeMeasurements(SubscribeMeasurementsRequest request, StreamObserver<Measurement> out) {
        // 1. Validieren, BEVOR irgendetwas gesendet wird (Fehler -> Interceptor -> Status)
        String stationId = request.getStationId();
        stationService.getStation(stationId); // INVALID_ARGUMENT (leer) / NOT_FOUND (unbekannt)
        WarningLevel filter = ProtoMapper.toDomainFilter(request.getWarningLevel());

        // 2. Registrieren: ab jetzt nur neue Messungen, kein Replay
        subscriptions.subscribe(stationId, filter, (ServerCallStreamObserver<Measurement>) out);
    }

    private Station toProto(com.example.floodmonitor.model.Station station) {
        return ProtoMapper.toProto(station, stationService.getCurrentWarningLevel(station.getId()));
    }
}
