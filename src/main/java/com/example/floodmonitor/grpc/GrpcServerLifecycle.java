package com.example.floodmonitor.grpc;

import io.grpc.BindableService;
import io.grpc.Server;
import io.grpc.ServerInterceptor;
import io.grpc.ServerInterceptors;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import io.grpc.protobuf.services.ProtoReflectionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.util.concurrent.TimeUnit;

/** Startet und stoppt den Netty-gRPC-Server zusammen mit dem Spring-Kontext. */
public class GrpcServerLifecycle implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(GrpcServerLifecycle.class);

    private final BindableService service;
    private final ServerInterceptor interceptor;
    private final String address;
    private final int port;
    private final Runnable beforeShutdown;
    private volatile Server server;

    /**
     * @param beforeShutdown läuft vor dem Herunterfahren, z. B. um offene Abos
     *                       sauber zu beenden (sonst wartet shutdown() auf sie).
     */
    public GrpcServerLifecycle(BindableService service, ServerInterceptor interceptor,
                               String address, int port, Runnable beforeShutdown) {
        this.beforeShutdown = beforeShutdown;
        this.service = service;
        this.interceptor = interceptor;
        this.address = address;
        this.port = port;
    }

    @Override
    public void start() {
        try {
            server = NettyServerBuilder.forAddress(new InetSocketAddress(address, port))
                    .addService(ServerInterceptors.intercept(service, interceptor))
                    .addService(ProtoReflectionService.newInstance()) // für grpcurl/Postman
                    .build()
                    .start();
            log.info("gRPC server listening on {}:{}", address, server.getPort());
        } catch (IOException e) {
            throw new UncheckedIOException("Could not start gRPC server on port " + port, e);
        }
    }

    @Override
    public void stop() {
        Server s = server;
        if (s == null) {
            return;
        }
        beforeShutdown.run();
        s.shutdown();
        try {
            if (!s.awaitTermination(5, TimeUnit.SECONDS)) {
                s.shutdownNow();
            }
        } catch (InterruptedException e) {
            s.shutdownNow();
            Thread.currentThread().interrupt();
        }
        server = null;
        log.info("gRPC server stopped");
    }

    @Override
    public boolean isRunning() {
        return server != null;
    }

    public int getPort() {
        return server == null ? -1 : server.getPort();
    }
}
