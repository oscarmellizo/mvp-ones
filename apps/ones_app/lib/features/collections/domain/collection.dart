enum CollectionType {
  private,
  couple,
  family,
  friends,
  pets,
  travel,
  home,
  projects,
  other;

  String get apiValue => name.toUpperCase();

  static CollectionType fromApi(Object? value) {
    final normalized = value?.toString().toLowerCase();
    return CollectionType.values.firstWhere(
      (type) => type.name == normalized,
      orElse: () => CollectionType.other,
    );
  }

  String label(String language) {
    final spanish = language.toLowerCase().startsWith('es');
    return switch (this) {
      CollectionType.private => spanish ? 'Privada' : 'Private',
      CollectionType.couple => spanish ? 'Pareja' : 'Couple',
      CollectionType.family => spanish ? 'Familia' : 'Family',
      CollectionType.friends => spanish ? 'Amigos' : 'Friends',
      CollectionType.pets => spanish ? 'Mascotas' : 'Pets',
      CollectionType.travel => spanish ? 'Viajes' : 'Travel',
      CollectionType.home => spanish ? 'Hogar' : 'Home',
      CollectionType.projects => spanish ? 'Proyectos' : 'Projects',
      CollectionType.other => spanish ? 'Otro' : 'Other',
    };
  }

  String get iconName => switch (this) {
        CollectionType.private => 'lock',
        CollectionType.couple => 'favorite',
        CollectionType.family => 'family',
        CollectionType.friends => 'group',
        CollectionType.pets => 'pets',
        CollectionType.travel => 'flight',
        CollectionType.home => 'home',
        CollectionType.projects => 'work',
        CollectionType.other => 'collections',
      };
}

class OnesCollection {
  final String id;
  final String ownerId;
  final String name;
  final String? description;
  final CollectionType type;
  final String? coverKey;
  final String? coverUrl;
  final DateTime? coverExpiresAt;
  final String? purpose;
  final DateTime createdAt;
  final DateTime updatedAt;
  final bool joinEnabled;
  final bool isFavorite;

  const OnesCollection({
    required this.id,
    required this.ownerId,
    required this.name,
    required this.description,
    required this.type,
    required this.coverKey,
    this.coverUrl,
    this.coverExpiresAt,
    required this.purpose,
    required this.createdAt,
    required this.updatedAt,
    required this.joinEnabled,
    this.isFavorite = false,
  });

  bool get isLifeCollection => purpose == 'LIFE';

  OnesCollection copyWithFavorite(bool value) => OnesCollection(
        id: id,
        ownerId: ownerId,
        name: name,
        description: description,
        type: type,
        coverKey: coverKey,
        coverUrl: coverUrl,
        coverExpiresAt: coverExpiresAt,
        purpose: purpose,
        createdAt: createdAt,
        updatedAt: updatedAt,
        joinEnabled: joinEnabled,
        isFavorite: value,
      );

  factory OnesCollection.fromJson(Map<String, dynamic> json) {
    return OnesCollection(
      id: json['id'] as String,
      ownerId: json['ownerId'] as String,
      name: json['name'] as String,
      description: json['description'] as String?,
      type: CollectionType.fromApi(json['type']),
      coverKey: json['coverKey'] as String?,
      coverUrl: json['coverUrl'] as String?,
      coverExpiresAt:
          DateTime.tryParse(json['coverExpiresAt']?.toString() ?? ''),
      purpose: json['purpose'] as String?,
      createdAt: DateTime.tryParse(json['createdAt']?.toString() ?? '') ??
          DateTime.fromMillisecondsSinceEpoch(0),
      updatedAt: DateTime.tryParse(json['updatedAt']?.toString() ?? '') ??
          DateTime.fromMillisecondsSinceEpoch(0),
      joinEnabled: json['joinEnabled'] == true,
      isFavorite: json['isFavorite'] == true,
    );
  }
}

class CollectionListPage {
  final List<OnesCollection> items;
  final String? nextToken;

  const CollectionListPage({
    required this.items,
    required this.nextToken,
  });

  factory CollectionListPage.fromJson(Map<String, dynamic> json) =>
      CollectionListPage(
        items: (json['items'] as List? ?? const [])
            .whereType<Map>()
            .map((item) =>
                OnesCollection.fromJson(Map<String, dynamic>.from(item)))
            .toList(growable: false),
        nextToken: json['nextToken'] as String?,
      );
}

class CollectionMember {
  final String memberKey;
  final String? userId;
  final String? email;
  final String? preferredName;
  final String status;
  final String? invitedByUserId;

  const CollectionMember({
    required this.memberKey,
    required this.userId,
    required this.email,
    this.preferredName,
    required this.status,
    required this.invitedByUserId,
  });

  factory CollectionMember.fromJson(Map<String, dynamic> json) =>
      CollectionMember(
        memberKey: json['memberKey'] as String? ?? '',
        userId: json['userId'] as String?,
        email: json['email'] as String?,
        preferredName: json['preferredName'] as String?,
        status: json['status'] as String? ?? 'PENDING',
        invitedByUserId: json['invitedByUserId'] as String?,
      );
}

class CollectionOwnerProfile {
  final String userId;
  final String? email;
  final String? preferredName;

  const CollectionOwnerProfile({
    required this.userId,
    required this.email,
    required this.preferredName,
  });

  factory CollectionOwnerProfile.fromJson(Map<String, dynamic> json) =>
      CollectionOwnerProfile(
        userId: json['userId'] as String? ?? '',
        email: json['email'] as String?,
        preferredName: json['preferredName'] as String?,
      );
}

class CollectionMembersPage {
  final List<CollectionMember> items;
  final String? nextToken;
  final CollectionOwnerProfile? owner;

  const CollectionMembersPage({
    required this.items,
    required this.nextToken,
    this.owner,
  });
}
