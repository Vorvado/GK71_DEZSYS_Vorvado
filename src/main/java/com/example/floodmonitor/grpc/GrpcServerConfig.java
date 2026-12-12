package com.example.floodmonitor.grpc;

import com.example.floodmonitor.grpc.error.ExceptionHandlingInterceptor;
import com.example.floodmonitor.grpc.subscription.MeasurementSubscriptionManager;
import com.example.floodmonitor.service.SimulationService;
import com.example.floodmonitor.service.StationService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring-Verdrahtung des gRPC-Servers. Spring verwaltet nur Lebenszyklus und
 * Abhängigkeiten; gRPC selbst braucht Spring nicht (siehe Tests).
 */
@Configuration
public class GrpcServerConfig {

    @Bean(destroyMethod = "close")
    public MeasurementSubscriptionManager measurementSubscriptionManager(
            SimulationService simulationService,
            @Value("${grpc.subscription.queue-capacity:100}") int queueCapacity) {
        MeasurementSubscriptionManager manager = new MeasurementSubscriptionManager(queueCapacity);
        simulationService.addListener(manager); // EIN Listener für alle Abos
        return manager;
    }

    @Bean
    public FloodMonitorGrpcService floodMonitorGrpcService(StationService stationService,
                                                           MeasurementSubscriptionManager subscriptions) {
        return new FloodMonitorGrpcService(stationService, subscriptions);
    }

    @Bean
    @ConditionalOnProperty(name = "grpc.server.enabled", havingValue = "true", matchIfMissing = true)
    public GrpcServerLifecycle grpcServerLifecycle(FloodMonitorGrpcService service,
                                                   MeasurementSubscriptionManager subscriptions,
                                                   @Value("${grpc.server.address:0.0.0.0}") String address,
                                                   @Value("${grpc.server.port:9090}") int port) {
        return new GrpcServerLifecycle(service, new ExceptionHandlingInterceptor(), address, port,
                subscriptions::close);
    }
}
