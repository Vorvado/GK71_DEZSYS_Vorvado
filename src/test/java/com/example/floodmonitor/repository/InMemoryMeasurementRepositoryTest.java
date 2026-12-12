package com.example.floodmonitor.repository;

import com.example.floodmonitor.support.TestData;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static com.example.floodmonitor.model.WarningLevel.NORMAL;
import static org.assertj.core.api.Assertions.assertThat;

class InMemoryMeasurementRepositoryTest {

    private static final Instant T0 = Instant.parse("2026-05-01T10:00:00Z");

    @Test
    void keepsOnlyConfiguredHistorySize() {
        var repo = new InMemoryMeasurementRepository(3);
        for (int i = 0; i < 5; i++) repo.save(TestData.measurement("ST-001", T0.plusSeconds(i), 300 + i, NORMAL));
        assertThat(repo.findByStationId("ST-001")).hasSize(3);
        assertThat(repo.findLatest("ST-001").orElseThrow().getWaterLevel()).isEqualTo(304);
    }

    @Test
    void supportsConcurrentWritesAndReads() throws InterruptedException {
        var repo = new InMemoryMeasurementRepository(100_000);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        for (int t = 0; t < 8; t++) {
            pool.submit(() -> {
                for (int i = 0; i < 1000; i++) {
                    repo.save(TestData.measurement("ST-001", T0.plusMillis(i), 300, NORMAL));
                    repo.findByStationId("ST-001");
                }
            });
        }
        pool.shutdown();
        assertThat(pool.awaitTermination(20, TimeUnit.SECONDS)).isTrue();
        assertThat(repo.findByStationId("ST-001")).hasSize(8000);
    }
}
