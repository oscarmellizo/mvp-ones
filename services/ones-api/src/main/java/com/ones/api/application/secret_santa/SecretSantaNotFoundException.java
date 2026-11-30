package com.ones.api.application.secret_santa;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.NOT_FOUND)
public class SecretSantaNotFoundException extends RuntimeException {
    public SecretSantaNotFoundException(String eventId) {
        super("Secret Santa game not found for event " + eventId);
    }
}
