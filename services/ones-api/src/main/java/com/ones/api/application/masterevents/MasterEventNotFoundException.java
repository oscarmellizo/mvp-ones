package com.ones.api.application.masterevents;

public class MasterEventNotFoundException extends RuntimeException {
    public MasterEventNotFoundException(String eventId) {
        super("Master Event not found: " + eventId);
    }
}
