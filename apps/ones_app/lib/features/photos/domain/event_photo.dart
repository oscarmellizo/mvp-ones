class EventPhoto {
  final String photoId;
  final String guestId;
  final DateTime? createdAt;
  final DateTime? uploadedAt;
  final String status;
  final String? originalUrl;
  final String? mediumUrl;
  final String? smallUrl;
  final bool shared;
  final String? ownerName;
  final String photoOrigin;
  final String? sharedByUserId;
  final String? sharedByName;
  final bool likedByMe;
  final int processingAttempts;
  final String? processingErrorCode;
  final bool processingRetryable;

  const EventPhoto({
    required this.photoId,
    required this.guestId,
    required this.createdAt,
    required this.uploadedAt,
    required this.status,
    required this.originalUrl,
    required this.mediumUrl,
    required this.smallUrl,
    required this.shared,
    required this.ownerName,
    this.photoOrigin = 'STANDARD',
    required this.sharedByUserId,
    required this.sharedByName,
    required this.likedByMe,
    this.processingAttempts = 0,
    this.processingErrorCode,
    this.processingRetryable = false,
  });
}
