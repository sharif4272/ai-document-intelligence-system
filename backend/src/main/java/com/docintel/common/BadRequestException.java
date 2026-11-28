package com.docintel.common;

/** Thrown for invalid client input (unsupported file, bad field value, ...). Mapped to HTTP 400. */
public class BadRequestException extends RuntimeException {

    public BadRequestException(String message) {
        super(message);
    }
}
