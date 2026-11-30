package com.ones.api.application.secret_santa;

import org.springframework.stereotype.Component;

import com.ones.api.application.complements.EventComplementModule;
import com.ones.api.domain.secret_santa.SecretSantaGame;

@Component
public class SecretSantaComplementModule implements EventComplementModule {

    private final SecretSantaService service;

    public SecretSantaComplementModule(SecretSantaService service) {
        this.service = service;
    }

    @Override
    public String id() {
        return "secret-santa";
    }

    @Override
    public String displayName() {
        return "Amigo Secreto";
    }

    @Override
    public String defaultTabLabel() {
        return "Amigo Secreto";
    }

    @Override
    public void initialize(String eventId, String ownerId) {
        service.initialize(eventId, ownerId);
    }

    @Override
    public void ensureCanDisable(String eventId) {
        var game = service.getGame(eventId);
        if (game.status() == SecretSantaGame.Status.DRAWING
                || game.status() == SecretSantaGame.Status.DRAWN) {
            throw new SecretSantaConflictException("Cancel the active draw before disabling this complement");
        }
    }
}
