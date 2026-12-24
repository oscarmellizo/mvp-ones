import 'package:flutter/material.dart';

class OfficialPhotoStar extends StatelessWidget {
  final String? ownerName;
  final String? photoOrigin;

  const OfficialPhotoStar({
    super.key,
    required this.ownerName,
    this.photoOrigin,
  });

  @override
  Widget build(BuildContext context) {
    final isProfessional = photoOrigin == 'PROFESSIONAL';
    final isOfficial = photoOrigin == 'ONES_OFFICIAL' ||
        (photoOrigin == null && ownerName?.trim() == 'Fotografía oficial');
    if (!isOfficial && !isProfessional) {
      return const SizedBox.shrink();
    }

    final label = isProfessional ? 'Foto profesional' : 'Fotografía oficial';
    return Tooltip(
      message: label,
      child: Semantics(
        label: label,
        child: Container(
          padding: EdgeInsets.symmetric(horizontal: isProfessional ? 7 : 0),
          width: isProfessional ? null : 24,
          height: 24,
          decoration: BoxDecoration(
            color: Colors.black.withValues(alpha: 0.55),
            borderRadius: BorderRadius.circular(14),
          ),
          alignment: Alignment.center,
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              const Icon(
                Icons.star,
                size: 16,
                color: Color(0xFFFFD700),
              ),
              if (isProfessional) ...[
                const SizedBox(width: 4),
                const Text(
                  'Foto profesional',
                  style: TextStyle(
                    color: Colors.white,
                    fontSize: 10,
                    fontWeight: FontWeight.w800,
                  ),
                ),
              ],
            ],
          ),
        ),
      ),
    );
  }
}
