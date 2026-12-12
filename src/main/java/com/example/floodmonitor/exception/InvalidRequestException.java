package com.example.floodmonitor.exception;

/** Ungültige Eingabe (fehlende ID, from nach to, Limit außerhalb des Bereichs, ...). */
public class InvalidRequestException extends RuntimeException {
    public InvalidRequestException(String message) {
        super(message);
    }
}
