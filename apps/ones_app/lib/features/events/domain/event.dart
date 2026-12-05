class Event {
  final String id;
  final String ownerId;
  final DateTime createdAt;
  final String title;
  final String objective;
  final String location;
  final DateTime startAt;
  final DateTime endAt;
  final String? coverKey;
  final bool allowGuestInvites;
  final bool inviteLinkEnabled;
  final List<String> frameIds;
  final String? eventCode;
  final String mode;
  final String? masterType;
  final String? masterEventId;
  final int? masterRevision;
  final bool masterPublished;
  final DateTime? salesCloseAt;
  final String? packageName;
  final String? packagePrice;
  final String? packageCurrency;
  final int? bibNumberMin;
  final int? bibNumberMax;

  const Event({
    required this.id,
    required this.ownerId,
    required this.createdAt,
    required this.title,
    required this.objective,
    required this.location,
    required this.startAt,
    required this.endAt,
    required this.coverKey,
    required this.allowGuestInvites,
    this.inviteLinkEnabled = true,
    this.frameIds = const [],
    this.eventCode,
    this.mode = 'NORMAL',
    this.masterType,
    this.masterEventId,
    this.masterRevision,
    this.masterPublished = false,
    this.salesCloseAt,
    this.packageName,
    this.packagePrice,
    this.packageCurrency,
    this.bibNumberMin,
    this.bibNumberMax,
  });

  bool get isMaster => mode == 'MASTER';
  bool get isClone => mode == 'CLONE';
}
