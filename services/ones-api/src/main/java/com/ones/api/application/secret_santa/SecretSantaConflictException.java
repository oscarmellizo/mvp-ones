package com.ones.api.application.secret_santa;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
public class SecretSantaConflictException extends RuntimeException {
    public SecretSantaConflictException(String message) {
        super(message);
    }
}
