package com.example.floodmonitor.grpc.error;

import io.grpc.ForwardingServerCallListener;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Server-Interceptor: fängt alle Exceptions, die eine Service-Methode wirft,
 * und beendet den Aufruf mit dem passenden gRPC-Status
 * (über {@link GrpcExceptionTranslator}). Dadurch braucht der Service-Code
 * kein try/catch und keine eigenen onError-Aufrufe für Fachfehler.
 */
public class ExceptionHandlingInterceptor implements ServerInterceptor {

    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
            ServerCall<ReqT, RespT> call, Metadata headers, ServerCallHandler<ReqT, RespT> next) {

        AtomicBoolean closed = new AtomicBoolean(false);
        ServerCall<ReqT, RespT> guardedCall = new io.grpc.ForwardingServerCall.SimpleForwardingServerCall<>(call) {
            @Override
            public void close(Status status, Metadata trailers) {
                if (closed.compareAndSet(false, true)) {
                    super.close(status, trailers);
                }
            }
        };

        ServerCall.Listener<ReqT> delegate;
        try {
            delegate = next.startCall(guardedCall, headers);
        } catch (RuntimeException e) {
            guardedCall.close(GrpcExceptionTranslator.toStatus(e), new Metadata());
            return new ServerCall.Listener<>() {
            };
        }

        return new ForwardingServerCallListener.SimpleForwardingServerCallListener<>(delegate) {
            @Override
            public void onMessage(ReqT message) {
                run(() -> super.onMessage(message));
            }

            @Override
            public void onHalfClose() {
                run(super::onHalfClose);
            }

            @Override
            public void onReady() {
                run(super::onReady);
            }

            private void run(Runnable r) {
                try {
                    r.run();
                } catch (RuntimeException e) {
                    guardedCall.close(GrpcExceptionTranslator.toStatus(e), new Metadata());
                }
            }
        };
    }
}
