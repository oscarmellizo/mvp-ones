package com.ones.api.domain.events;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

public class Event {

    private final String eventId;
    private final String ownerId;
    private final Instant createdAt;
    private final String title;
    private final String objective;
    private final String location;
    private final Instant startAt;
    private final Instant endAt;
    private final String coverKey;
    private final boolean allowGuestInvites;
    private final boolean inviteLinkEnabled;
    private final List<String> frameIds;
    private final String eventCode;
    private final MasterEventType masterType;
    private final String masterEventId;
    private final Long masterRevision;
    private final boolean masterPublished;
    private final Instant salesCloseAt;
    private final String packageName;
    private final String packagePrice;
    private final String packageCurrency;
    private final Integer bibNumberMin;
    private final Integer bibNumberMax;

    public Event(
            String eventId,
            String ownerId,
            Instant createdAt,
            String title,
            String objective,
            String location,
            Instant startAt,
            Instant endAt,
            String coverKey,
            boolean allowGuestInvites,
            boolean inviteLinkEnabled,
            List<String> frameIds,
            String eventCode
    ) {
        this(eventId, ownerId, createdAt, title, objective, location, startAt, endAt,
                coverKey, allowGuestInvites, inviteLinkEnabled, frameIds, eventCode,
                null, null, null);
    }

    public Event(
            String eventId,
            String ownerId,
            Instant createdAt,
            String title,
            String objective,
            String location,
            Instant startAt,
            Instant endAt,
            String coverKey,
            boolean allowGuestInvites,
            boolean inviteLinkEnabled,
            List<String> frameIds,
            String eventCode,
            MasterEventType masterType,
            String masterEventId,
            Long masterRevision
    ) {
        this(eventId, ownerId, createdAt, title, objective, location, startAt, endAt,
                coverKey, allowGuestInvites, inviteLinkEnabled, frameIds, eventCode,
                masterType, masterEventId, masterRevision, false, null, null, null, null);
    }

    public Event(
            String eventId,
            String ownerId,
            Instant createdAt,
            String title,
            String objective,
            String location,
            Instant startAt,
            Instant endAt,
            String coverKey,
            boolean allowGuestInvites,
            boolean inviteLinkEnabled,
            List<String> frameIds,
            String eventCode,
            MasterEventType masterType,
            String masterEventId,
            Long masterRevision,
            boolean masterPublished,
            Instant salesCloseAt,
            String packageName,
            String packagePrice,
            String packageCurrency
    ) {
        this(eventId, ownerId, createdAt, title, objective, location, startAt, endAt,
                coverKey, allowGuestInvites, inviteLinkEnabled, frameIds, eventCode,
                masterType, masterEventId, masterRevision, masterPublished, salesCloseAt,
                packageName, packagePrice, packageCurrency, null, null);
    }

    public Event(
            String eventId,
            String ownerId,
            Instant createdAt,
            String title,
            String objective,
            String location,
            Instant startAt,
            Instant endAt,
            String coverKey,
            boolean allowGuestInvites,
            boolean inviteLinkEnabled,
            List<String> frameIds,
            String eventCode,
            MasterEventType masterType,
            String masterEventId,
            Long masterRevision,
            boolean masterPublished,
            Instant salesCloseAt,
            String packageName,
            String packagePrice,
            String packageCurrency,
            Integer bibNumberMin,
            Integer bibNumberMax
    ) {
        this.eventId = Objects.requireNonNull(eventId);
        this.ownerId = Objects.requireNonNull(ownerId);
        this.createdAt = Objects.requireNonNull(createdAt);
        this.title = Objects.requireNonNull(title);
        this.objective = Objects.requireNonNull(objective);
        this.location = Objects.requireNonNull(location);
        this.startAt = Objects.requireNonNull(startAt);
        this.endAt = Objects.requireNonNull(endAt);
        this.coverKey = coverKey;
        this.allowGuestInvites = allowGuestInvites;
        this.inviteLinkEnabled = inviteLinkEnabled;
        this.frameIds = frameIds == null ? List.of() : List.copyOf(frameIds);
        this.eventCode = eventCode;
        this.masterType = masterType;
        this.masterEventId = masterEventId;
        this.masterRevision = masterRevision;
        this.masterPublished = masterPublished;
        this.salesCloseAt = salesCloseAt;
        this.packageName = packageName;
        this.packagePrice = packagePrice;
        this.packageCurrency = packageCurrency;
        this.bibNumberMin = bibNumberMin;
        this.bibNumberMax = bibNumberMax;
        if (masterEventId != null && masterType != null) {
            throw new IllegalArgumentException("A clone cannot be a Master Event");
        }
    }

    public String getEventCode() {
        return eventCode;
    }

    public String getEventId() {
        return eventId;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getTitle() {
        return title;
    }

    public String getObjective() {
        return objective;
    }

    public String getLocation() {
        return location;
    }

    public Instant getStartAt() {
        return startAt;
    }

    public Instant getEndAt() {
        return endAt;
    }

    public String getCoverKey() {
        return coverKey;
    }

    public boolean isAllowGuestInvites() {
        return allowGuestInvites;
    }

    public boolean isInviteLinkEnabled() {
        return inviteLinkEnabled;
    }

    public List<String> getFrameIds() {
        return frameIds;
    }

    public MasterEventType getMasterType() {
        return masterType;
    }

    public String getMasterEventId() {
        return masterEventId;
    }

    public Long getMasterRevision() {
        return masterRevision;
    }

    public boolean isMasterPublished() {
        return masterPublished;
    }

    public Instant getSalesCloseAt() {
        return salesCloseAt;
    }

    public String getPackageName() {
        return packageName;
    }

    public String getPackagePrice() {
        return packagePrice;
    }

    public String getPackageCurrency() {
        return packageCurrency;
    }

    public Integer getBibNumberMin() {
        return bibNumberMin;
    }

    public Integer getBibNumberMax() {
        return bibNumberMax;
    }

    public Event withMasterConfiguration(
            boolean published,
            Instant closeAt,
            String nextPackageName,
            String nextPackagePrice,
            String nextPackageCurrency
    ) {
        return withMasterConfiguration(
                published, closeAt, nextPackageName, nextPackagePrice, nextPackageCurrency,
                bibNumberMin, bibNumberMax);
    }

    public Event withMasterConfiguration(
            boolean published,
            Instant closeAt,
            String nextPackageName,
            String nextPackagePrice,
            String nextPackageCurrency,
            Integer nextBibNumberMin,
            Integer nextBibNumberMax
    ) {
        if (getMode() != Mode.MASTER) throw new IllegalStateException("Event is not a Master Event");
        return new Event(eventId, ownerId, createdAt, title, objective, location, startAt, endAt,
                coverKey, allowGuestInvites, inviteLinkEnabled, frameIds, eventCode,
                masterType, null, masterRevision == null ? 1L : masterRevision + 1L,
                published, closeAt, nextPackageName, nextPackagePrice, nextPackageCurrency,
                nextBibNumberMin, nextBibNumberMax);
    }

    public Mode getMode() {
        if (masterEventId != null) return Mode.CLONE;
        return masterType != null ? Mode.MASTER : Mode.NORMAL;
    }

    public enum Mode {
        NORMAL,
        MASTER,
        CLONE
    }

    public enum MasterEventType {
        RACE,
        CONCERT
    }
}
