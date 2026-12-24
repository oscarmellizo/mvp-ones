import 'package:flutter/material.dart';

class OfficialPhotoStar extends StatelessWidget {
  final String? ownerName;

  const OfficialPhotoStar({super.key, required this.ownerName});

  @override
  Widget build(BuildContext context) {
    if (ownerName?.trim() != 'Fotografía oficial') {
      return const SizedBox.shrink();
    }

    return Tooltip(
      message: 'Fotografía oficial',
      child: Semantics(
        label: 'Fotografía oficial',
        child: Container(
          width: 24,
          height: 24,
          decoration: BoxDecoration(
            color: Colors.black.withValues(alpha: 0.55),
            shape: BoxShape.circle,
          ),
          alignment: Alignment.center,
          child: const Icon(
            Icons.star,
            size: 16,
            color: Color(0xFFFFD700),
          ),
        ),
      ),
    );
  }
}
