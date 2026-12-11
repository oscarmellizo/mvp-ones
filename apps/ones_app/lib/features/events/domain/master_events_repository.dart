import 'master_event_discovery.dart';

abstract interface class MasterEventsRepository {
  Future<MasterEventsPage> listMasterEvents({int limit = 20, String? cursor});

  Future<List<MasterCollaborator>> listMasterCollaborators(
    String eventId, {
    int limit = 100,
  });

  Future<MasterCollaborator> assignMasterPhotographer({
    required String eventId,
    required String email,
  });

  Future<void> revokeMasterPhotographer({
    required String eventId,
    required String userId,
  });

  Future<MasterEventConfiguration> updateMasterEvent({
    required String eventId,
    required bool published,
    required String packageName,
    required String packagePrice,
    required String packageCurrency,
    required int bibNumberMin,
    required int bibNumberMax,
  });

  Future<String> createMasterClone(
    String masterEventId, {
    required String idempotencyKey,
  });

  Future<MasterPackageRequest> createMasterPackageRequest({
    required String cloneEventId,
    required List<String> bibNumbers,
    required String idempotencyKey,
  });

  Future<MasterPackageRequestsPage> listMasterPackageRequests(
    String cloneEventId, {
    int limit = 20,
    String? cursor,
  });

  Future<MasterPackageRequest> updateMasterPackageRequestBibs({
    required String cloneEventId,
    required String requestId,
    required int revision,
    required List<String> bibNumbers,
  });

  Future<MasterPackageRequestsPage> listAdminMasterPackageRequests(
    String masterEventId, {
    String status = 'PENDING',
    int limit = 20,
    String? cursor,
  });

  Future<MasterPackageRequest> transitionMasterPackageRequest({
    required String masterEventId,
    required String requestId,
    required int revision,
    required bool approve,
    String? rejectionReason,
  });

  Future<MasterAuditPage> listMasterAudit(
    String masterEventId, {
    String? bibNumber,
    String? actorEmail,
    String? cloneEventId,
    String? requestId,
    String? photoId,
    int limit = 20,
    String? cursor,
  });

  Future<MasterBibDetectionsPage> listMasterBibDetections(
    String masterEventId, {
    String status = 'REVIEW_REQUIRED',
    int limit = 50,
    String? cursor,
  });

  Future<MasterBibDetection> reviewMasterBibDetection({
    required String masterEventId,
    required String detectionId,
    required int revision,
    required String bibNumber,
    required String status,
  });

  Future<MasterPhotoBackfillPage> enqueueMasterPhotoBackfill(
    String masterEventId, {
    int limit = 100,
    String? cursor,
  });
}

class MasterCollaborator {
  final String eventId;
  final String userId;
  final String role;
  final DateTime assignedAt;
  final String? email;
  final String? displayName;

  const MasterCollaborator({
    required this.eventId,
    required this.userId,
    required this.role,
    required this.assignedAt,
    this.email,
    this.displayName,
  });

  factory MasterCollaborator.fromJson(Map<String, dynamic> json) {
    return MasterCollaborator(
      eventId: json['eventId'] as String,
      userId: json['userId'] as String,
      role: json['role'] as String,
      assignedAt: DateTime.parse(json['assignedAt'] as String),
      email: json['email'] as String?,
      displayName: json['displayName'] as String?,
    );
  }
}

class MasterEventConfiguration {
  final String eventId;
  final bool published;
  final int revision;
  final DateTime? salesCloseAt;
  final String packageName;
  final String packagePrice;
  final String packageCurrency;
  final int bibNumberMin;
  final int bibNumberMax;

  const MasterEventConfiguration({
    required this.eventId,
    required this.published,
    required this.revision,
    required this.salesCloseAt,
    required this.packageName,
    required this.packagePrice,
    required this.packageCurrency,
    required this.bibNumberMin,
    required this.bibNumberMax,
  });
}

class MasterAuditEntry {
  final String auditId;
  final String masterEventId;
  final String? cloneEventId;
  final String? requestId;
  final String actorId;
  final String? actorEmail;
  final String entityType;
  final String entityId;
  final String action;
  final String? previousState;
  final String? newState;
  final String? bibNumber;
  final String? photoId;
  final String result;
  final DateTime occurredAt;

  const MasterAuditEntry({
    required this.auditId,
    required this.masterEventId,
    this.cloneEventId,
    this.requestId,
    required this.actorId,
    this.actorEmail,
    required this.entityType,
    required this.entityId,
    required this.action,
    this.previousState,
    this.newState,
    this.bibNumber,
    this.photoId,
    required this.result,
    required this.occurredAt,
  });

  factory MasterAuditEntry.fromJson(Map<String, dynamic> json) =>
      MasterAuditEntry(
        auditId: json['auditId'] as String,
        masterEventId: json['masterEventId'] as String,
        cloneEventId: json['cloneEventId'] as String?,
        requestId: json['requestId'] as String?,
        actorId: json['actorId'] as String,
        actorEmail: json['actorEmail'] as String?,
        entityType: json['entityType'] as String,
        entityId: json['entityId'] as String,
        action: json['action'] as String,
        previousState: json['previousState'] as String?,
        newState: json['newState'] as String?,
        bibNumber: json['bibNumber'] as String?,
        photoId: json['photoId'] as String?,
        result: json['result'] as String,
        occurredAt: DateTime.parse(json['occurredAt'] as String),
      );
}

class MasterAuditPage {
  final List<MasterAuditEntry> items;
  final String? nextCursor;

  const MasterAuditPage({required this.items, this.nextCursor});
}

class MasterBibDetection {
  final String detectionId;
  final String masterEventId;
  final String photoId;
  final String bibNumber;
  final String detectedBib;
  final double confidence;
  final String status;
  final DateTime capturedAt;
  final int revision;

  const MasterBibDetection({
    required this.detectionId,
    required this.masterEventId,
    required this.photoId,
    required this.bibNumber,
    required this.detectedBib,
    required this.confidence,
    required this.status,
    required this.capturedAt,
    required this.revision,
  });

  factory MasterBibDetection.fromJson(Map<String, dynamic> json) =>
      MasterBibDetection(
        detectionId: json['detectionId'] as String,
        masterEventId: json['masterEventId'] as String,
        photoId: json['photoId'] as String,
        bibNumber: json['bibNumber'] as String,
        detectedBib: json['detectedBib'] as String,
        confidence: (json['confidence'] as num).toDouble(),
        status: json['status'] as String,
        capturedAt: DateTime.parse(json['capturedAt'] as String),
        revision: json['revision'] as int,
      );
}

class MasterBibDetectionsPage {
  final List<MasterBibDetection> items;
  final String? nextCursor;

  const MasterBibDetectionsPage({required this.items, this.nextCursor});
}

class MasterPhotoBackfillPage {
  final int enqueued;
  final String? nextCursor;

  const MasterPhotoBackfillPage({required this.enqueued, this.nextCursor});
}
