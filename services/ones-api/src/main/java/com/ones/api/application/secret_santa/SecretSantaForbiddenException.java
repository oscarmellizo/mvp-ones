package com.ones.api.application.secret_santa;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.FORBIDDEN)
public class SecretSantaForbiddenException extends RuntimeException {
    public SecretSantaForbiddenException() {
        super("Not authorized to access this Secret Santa operation");
    }
}
