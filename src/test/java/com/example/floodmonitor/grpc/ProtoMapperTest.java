package com.example.floodmonitor.grpc;

import com.example.floodmonitor.exception.InvalidRequestException;
import com.example.floodmonitor.grpc.mapper.ProtoMapper;
import com.example.floodmonitor.model.Location;
import com.example.floodmonitor.model.Measurement;
import com.example.floodmonitor.model.Station;
import com.example.floodmonitor.model.StationStatus;
import com.example.floodmonitor.model.WarningLevel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProtoMapperTest {

    @Test
    void timestampRoundTripKeepsNanoseconds() {
        Instant t = Instant.parse("2026-12-12T10:15:30.123456789Z");
        var ts = ProtoMapper.toProto(t);
        assertThat(ts.getSeconds()).isEqualTo(t.getEpochSecond());
        assertThat(ts.getNanos()).isEqualTo(123_456_789);
        assertThat(ProtoMapper.toInstant(ts)).isEqualTo(t);
    }

    @Test
    void timestampBeforeEpochRoundTrip() {
        Instant t = Instant.parse("1960-01-01T00:00:00.5Z");
        assertThat(ProtoMapper.toInstant(ProtoMapper.toProto(t))).isEqualTo(t);
    }

    @ParameterizedTest
    @EnumSource(WarningLevel.class)
    void warningLevelRoundTrip(WarningLevel level) {
        var proto = ProtoMapper.toProto(level);
        assertThat(proto.name()).isEqualTo("WARNING_LEVEL_" + level.name());
        assertThat(ProtoMapper.toDomainFilter(proto)).isEqualTo(level);
    }

    @ParameterizedTest
    @EnumSource(StationStatus.class)
    void stationStatusRoundTrip(StationStatus status) {
        var proto = ProtoMapper.toProto(status);
        assertThat(proto.name()).isEqualTo("STATION_STATUS_" + status.name());
        assertThat(ProtoMapper.toDomain(proto)).isEqualTo(status);
    }

    @Test
    void unspecifiedMeansNoFilterAndUnrecognizedIsRejected() {
        assertThat(ProtoMapper.toDomainFilter(com.example.floodmonitor.grpc.v1.WarningLevel.WARNING_LEVEL_UNSPECIFIED)).isNull();
        assertThatThrownBy(() -> ProtoMapper.toDomainFilter(com.example.floodmonitor.grpc.v1.WarningLevel.UNRECOGNIZED))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void mapsMeasurementCompletely() {
        Instant t = Instant.parse("2026-12-12T10:00:00.250Z");
        var m = new Measurement("ST-001", t, 455.5, 1800.25, 12.5, -1.5, 42,
                StationStatus.MAINTENANCE, WarningLevel.WARNING);
        var p = ProtoMapper.toProto(m);
        assertThat(p.getStationId()).isEqualTo("ST-001");
        assertThat(ProtoMapper.toInstant(p.getTimestamp())).isEqualTo(t);
        assertThat(p.getWaterLevel()).isEqualTo(455.5);
        assertThat(p.getFlowRate()).isEqualTo(1800.25);
        assertThat(p.getRainfall()).isEqualTo(12.5);
        assertThat(p.getTemperature()).isEqualTo(-1.5);
        assertThat(p.getBatteryLevel()).isEqualTo(42);
        assertThat(p.getStatus()).isEqualTo(com.example.floodmonitor.grpc.v1.StationStatus.STATION_STATUS_MAINTENANCE);
        assertThat(p.getWarningLevel()).isEqualTo(com.example.floodmonitor.grpc.v1.WarningLevel.WARNING_LEVEL_WARNING);
    }

    @Test
    void mapsStationCompletely() {
        var s = new Station("ST-002", "Linz", "Donau", new Location(48.3069, 14.2858),
                400, 600, 750, 1700, false, StationStatus.OFFLINE);
        var p = ProtoMapper.toProto(s, WarningLevel.UNKNOWN);
        assertThat(p.getId()).isEqualTo("ST-002");
        assertThat(p.getName()).isEqualTo("Linz");
        assertThat(p.getRiver()).isEqualTo("Donau");
        assertThat(p.getLocation().getLatitude()).isEqualTo(48.3069);
        assertThat(p.getLocation().getLongitude()).isEqualTo(14.2858);
        assertThat(p.getNormalWaterLevel()).isEqualTo(400);
        assertThat(p.getWarningWaterLevel()).isEqualTo(600);
        assertThat(p.getCriticalWaterLevel()).isEqualTo(750);
        assertThat(p.getIsActive()).isFalse();
        assertThat(p.getStatus()).isEqualTo(com.example.floodmonitor.grpc.v1.StationStatus.STATION_STATUS_OFFLINE);
        assertThat(p.getCurrentWarningLevel()).isEqualTo(com.example.floodmonitor.grpc.v1.WarningLevel.WARNING_LEVEL_UNKNOWN);
    }
}
