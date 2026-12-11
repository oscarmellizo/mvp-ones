class MasterEventDiscoveryItem {
  final String eventId;
  final String title;
  final String description;
  final String location;
  final DateTime startAt;
  final DateTime endAt;
  final String packageName;
  final String packagePrice;
  final String packageCurrency;
  final DateTime? salesCloseAt;

  const MasterEventDiscoveryItem({
    required this.eventId,
    required this.title,
    required this.description,
    required this.location,
    required this.startAt,
    required this.endAt,
    required this.packageName,
    required this.packagePrice,
    required this.packageCurrency,
    this.salesCloseAt,
  });

  factory MasterEventDiscoveryItem.fromJson(Map<String, dynamic> json) {
    DateTime date(String key) {
      final value = DateTime.tryParse(json[key] as String? ?? '');
      if (value == null) {
        throw FormatException('Invalid Master Event date: $key');
      }
      return value;
    }

    DateTime? optionalDate(String key) {
      final rawValue = json[key] as String?;
      if (rawValue == null || rawValue.isEmpty) return null;
      final value = DateTime.tryParse(rawValue);
      if (value == null) {
        throw FormatException('Invalid Master Event date: $key');
      }
      return value;
    }

    return MasterEventDiscoveryItem(
      eventId: json['eventId'] as String,
      title: json['title'] as String,
      description: json['description'] as String? ?? '',
      location: json['location'] as String? ?? '',
      startAt: date('startAt'),
      endAt: date('endAt'),
      packageName: json['packageName'] as String? ?? '',
      packagePrice: json['packagePrice'] as String? ?? '',
      packageCurrency: json['packageCurrency'] as String? ?? '',
      salesCloseAt: optionalDate('salesCloseAt'),
    );
  }
}

class MasterEventsPage {
  final List<MasterEventDiscoveryItem> items;
  final String? nextCursor;

  const MasterEventsPage({required this.items, this.nextCursor});
}

class MasterPackageRequest {
  final String requestId;
  final String masterEventId;
  final String cloneEventId;
  final String requesterId;
  final List<String> bibNumbers;
  final String status;
  final String packageName;
  final String packagePrice;
  final String packageCurrency;
  final DateTime createdAt;
  final DateTime updatedAt;
  final int revision;
  final String? rejectionReason;

  const MasterPackageRequest({
    required this.requestId,
    required this.masterEventId,
    required this.cloneEventId,
    required this.requesterId,
    required this.bibNumbers,
    required this.status,
    required this.packageName,
    required this.packagePrice,
    required this.packageCurrency,
    required this.createdAt,
    required this.updatedAt,
    required this.revision,
    this.rejectionReason,
  });

  factory MasterPackageRequest.fromJson(Map<String, dynamic> json) {
    DateTime date(String key) {
      final value = DateTime.tryParse(json[key] as String? ?? '');
      if (value == null) {
        throw FormatException('Invalid Master Package Request date: $key');
      }
      return value;
    }

    return MasterPackageRequest(
      requestId: json['requestId'] as String,
      masterEventId: json['masterEventId'] as String,
      cloneEventId: json['cloneEventId'] as String,
      requesterId: json['requesterId'] as String,
      bibNumbers: (json['bibNumbers'] as List<dynamic>)
          .map((value) => value as String)
          .toList(growable: false),
      status: json['status'] as String,
      packageName: json['packageName'] as String,
      packagePrice: json['packagePrice'] as String,
      packageCurrency: json['packageCurrency'] as String,
      createdAt: date('createdAt'),
      updatedAt: date('updatedAt'),
      revision: json['revision'] as int,
      rejectionReason: json['rejectionReason'] as String?,
    );
  }
}

class MasterPackageRequestsPage {
  final List<MasterPackageRequest> items;
  final String? nextCursor;

  const MasterPackageRequestsPage({required this.items, this.nextCursor});
}
