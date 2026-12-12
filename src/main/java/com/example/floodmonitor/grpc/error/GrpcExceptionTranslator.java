package com.example.floodmonitor.grpc.error;

import com.example.floodmonitor.exception.InvalidRequestException;
import com.example.floodmonitor.exception.MeasurementNotFoundException;
import com.example.floodmonitor.exception.StationNotFoundException;
import io.grpc.Status;
import io.grpc.StatusException;
import io.grpc.StatusRuntimeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.RejectedExecutionException;

/**
 * Zentrale Stelle für die Zuordnung Exception -> gRPC-Status.
 * Wird vom {@link ExceptionHandlingInterceptor} (Unary) und vom
 * Streaming-Code (Subscription) gemeinsam verwendet.
 *
 * Es werden nur kurze, fachliche Beschreibungen an den Client geschickt,
 * niemals Stacktraces oder interne Klassennamen.
 */
public final class GrpcExceptionTranslator {

    private static final Logger log = LoggerFactory.getLogger(GrpcExceptionTranslator.class);

    private GrpcExceptionTranslator() {
    }

    public static Status toStatus(Throwable t) {
        if (t instanceof StatusRuntimeException sre) {
            return sre.getStatus();
        }
        if (t instanceof StatusException se) {
            return se.getStatus();
        }
        if (t instanceof InvalidRequestException || t instanceof IllegalArgumentException) {
            return Status.INVALID_ARGUMENT.withDescription(t.getMessage());
        }
        if (t instanceof StationNotFoundException || t instanceof MeasurementNotFoundException) {
            return Status.NOT_FOUND.withDescription(t.getMessage());
        }
        if (t instanceof RejectedExecutionException) {
            return Status.UNAVAILABLE.withDescription("Service temporarily unavailable, please retry");
        }
        // Unerwartet: intern loggen, nach außen nur eine neutrale Meldung.
        log.error("Unexpected error in gRPC call", t);
        return Status.INTERNAL.withDescription("Internal server error");
    }

    public static StatusRuntimeException toException(Throwable t) {
        return toStatus(t).asRuntimeException();
    }
}
