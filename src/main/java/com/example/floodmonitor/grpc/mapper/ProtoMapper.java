package com.example.floodmonitor.grpc.mapper;

import com.example.floodmonitor.exception.InvalidRequestException;
import com.example.floodmonitor.model.Location;
import com.example.floodmonitor.model.Measurement;
import com.example.floodmonitor.model.StationStatus;
import com.example.floodmonitor.model.WarningLevel;
import com.google.protobuf.Timestamp;

import java.time.Instant;

/**
 * Wandelt zwischen Domänenklassen (com.example.floodmonitor.model) und den
 * generierten Protocol-Buffer-Klassen (com.example.floodmonitor.grpc.v1) um.
 *
 * Enum-Konvention: Domäne NORMAL <-> Wire WARNING_LEVEL_NORMAL usw.
 * UNSPECIFIED (0) existiert nur auf dem Draht und bedeutet "kein Wert / kein Filter".
 */
public final class ProtoMapper {

    private ProtoMapper() {
    }

    // ---------------------------------------------------------------- Zeit

    public static Timestamp toProto(Instant instant) {
        return Timestamp.newBuilder()
                .setSeconds(instant.getEpochSecond())
                .setNanos(instant.getNano())
                .build();
    }

    public static Instant toInstant(Timestamp ts) {
        return Instant.ofEpochSecond(ts.getSeconds(), ts.getNanos());
    }

    // ---------------------------------------------------------------- Enums

    public static com.example.floodmonitor.grpc.v1.WarningLevel toProto(WarningLevel level) {
        if (level == null) {
            return com.example.floodmonitor.grpc.v1.WarningLevel.WARNING_LEVEL_UNSPECIFIED;
        }
        return switch (level) {
            case NORMAL -> com.example.floodmonitor.grpc.v1.WarningLevel.WARNING_LEVEL_NORMAL;
            case WARNING -> com.example.floodmonitor.grpc.v1.WarningLevel.WARNING_LEVEL_WARNING;
            case CRITICAL -> com.example.floodmonitor.grpc.v1.WarningLevel.WARNING_LEVEL_CRITICAL;
            case UNKNOWN -> com.example.floodmonitor.grpc.v1.WarningLevel.WARNING_LEVEL_UNKNOWN;
        };
    }

    /**
     * @return Domänen-Warnstufe oder {@code null}, wenn UNSPECIFIED (= kein Filter).
     * @throws InvalidRequestException bei unbekannten Zahlenwerten (UNRECOGNIZED)
     */
    public static WarningLevel toDomainFilter(com.example.floodmonitor.grpc.v1.WarningLevel level) {
        return switch (level) {
            case WARNING_LEVEL_UNSPECIFIED -> null;
            case WARNING_LEVEL_NORMAL -> WarningLevel.NORMAL;
            case WARNING_LEVEL_WARNING -> WarningLevel.WARNING;
            case WARNING_LEVEL_CRITICAL -> WarningLevel.CRITICAL;
            case WARNING_LEVEL_UNKNOWN -> WarningLevel.UNKNOWN;
            case UNRECOGNIZED -> throw new InvalidRequestException("warning_level has an unknown value");
        };
    }

    public static com.example.floodmonitor.grpc.v1.StationStatus toProto(StationStatus status) {
        if (status == null) {
            return com.example.floodmonitor.grpc.v1.StationStatus.STATION_STATUS_UNSPECIFIED;
        }
        return switch (status) {
            case ONLINE -> com.example.floodmonitor.grpc.v1.StationStatus.STATION_STATUS_ONLINE;
            case MAINTENANCE -> com.example.floodmonitor.grpc.v1.StationStatus.STATION_STATUS_MAINTENANCE;
            case OFFLINE -> com.example.floodmonitor.grpc.v1.StationStatus.STATION_STATUS_OFFLINE;
        };
    }

    public static StationStatus toDomain(com.example.floodmonitor.grpc.v1.StationStatus status) {
        return switch (status) {
            case STATION_STATUS_ONLINE -> StationStatus.ONLINE;
            case STATION_STATUS_MAINTENANCE -> StationStatus.MAINTENANCE;
            case STATION_STATUS_OFFLINE -> StationStatus.OFFLINE;
            case STATION_STATUS_UNSPECIFIED, UNRECOGNIZED -> null;
        };
    }

    // ---------------------------------------------------------------- Objekte

    public static com.example.floodmonitor.grpc.v1.Location toProto(Location location) {
        return com.example.floodmonitor.grpc.v1.Location.newBuilder()
                .setLatitude(location.getLatitude())
                .setLongitude(location.getLongitude())
                .build();
    }

    public static com.example.floodmonitor.grpc.v1.Station toProto(
            com.example.floodmonitor.model.Station station, WarningLevel currentWarningLevel) {
        var builder = com.example.floodmonitor.grpc.v1.Station.newBuilder()
                .setId(station.getId())
                .setName(station.getName())
                .setRiver(station.getRiver())
                .setNormalWaterLevel(station.getNormalWaterLevel())
                .setWarningWaterLevel(station.getWarningWaterLevel())
                .setCriticalWaterLevel(station.getCriticalWaterLevel())
                .setIsActive(station.isActive())
                .setCurrentWarningLevel(toProto(currentWarningLevel))
                .setStatus(toProto(station.getStatus()));
        if (station.getLocation() != null) {
            builder.setLocation(toProto(station.getLocation()));
        }
        return builder.build();
    }

    public static com.example.floodmonitor.grpc.v1.Measurement toProto(Measurement m) {
        return com.example.floodmonitor.grpc.v1.Measurement.newBuilder()
                .setStationId(m.getStationId())
                .setTimestamp(toProto(m.getTimestamp()))
                .setWaterLevel(m.getWaterLevel())
                .setFlowRate(m.getFlowRate())
                .setRainfall(m.getRainfall())
                .setTemperature(m.getTemperature())
                .setBatteryLevel(m.getBatteryLevel())
                .setStatus(toProto(m.getStatus()))
                .setWarningLevel(toProto(m.getWarningLevel()))
                .build();
    }
}
