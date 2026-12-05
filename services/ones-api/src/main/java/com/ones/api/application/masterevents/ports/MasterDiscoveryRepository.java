package com.ones.api.application.masterevents.ports;

import java.time.Instant;
import java.util.List;

public interface MasterDiscoveryRepository {

    Page listPublished(String type, int limit, String afterSortKey, Instant now);

    record Page(List<Entry> items, String nextSortKey) {
    }

    record Entry(
            String eventId,
            String type,
            String title,
            String description,
            String location,
            Instant startAt,
            Instant endAt,
            long revision,
            String packageName,
            String packagePrice,
            String packageCurrency,
            Instant salesCloseAt
    ) {
    }
}
