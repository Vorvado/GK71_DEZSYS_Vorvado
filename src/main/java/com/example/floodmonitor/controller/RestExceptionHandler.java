package com.example.floodmonitor.controller;

import com.example.floodmonitor.exception.InvalidRequestException;
import com.example.floodmonitor.exception.MeasurementNotFoundException;
import com.example.floodmonitor.exception.StationNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Zentrale Abbildung der Fach-Exceptions auf HTTP-Statuscodes (nur REST; gRPC hat einen eigenen Mapper). */
@RestControllerAdvice
public class RestExceptionHandler {

    @ExceptionHandler({StationNotFoundException.class, MeasurementNotFoundException.class})
    public ProblemDetail notFound(RuntimeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(InvalidRequestException.class)
    public ProblemDetail badRequest(InvalidRequestException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }
}
