import 'package:flutter/material.dart';
import 'package:provider/provider.dart';

import '../../../../core/i18n/translations_service.dart';
import '../../../../core/ui/ones_colors.dart';

bool shouldShowEventPhotoActions({
  required int tabIndex,
  required bool tournamentEnabled,
  required bool secretSantaEnabled,
  bool photographerEnabled = false,
  bool organizerEnabled = false,
}) {
  final professionalCount =
      (photographerEnabled ? 1 : 0) + (organizerEnabled ? 1 : 0);
  final photographerIndex = photographerEnabled ? 2 : null;
  final organizerIndex =
      organizerEnabled ? 2 + (photographerEnabled ? 1 : 0) : null;
  final tournamentIndex = tournamentEnabled ? 2 + professionalCount : null;
  final secretSantaIndex = secretSantaEnabled
      ? 2 + professionalCount + (tournamentEnabled ? 1 : 0)
      : null;
  return tabIndex != photographerIndex &&
      tabIndex != organizerIndex &&
      tabIndex != tournamentIndex &&
      tabIndex != secretSantaIndex;
}

class EventDetailTabs extends StatelessWidget {
  final int index;
  final ValueChanged<int> onChanged;
  final Key? galleryKey;
  final Key? detailsKey;
  final bool showTournament;
  final bool showSecretSanta;
  final bool showPhotographer;
  final bool showOrganizer;
  final int? tournamentIndex;
  final int? secretSantaIndex;

  const EventDetailTabs({
    super.key,
    required this.index,
    required this.onChanged,
    this.galleryKey,
    this.detailsKey,
    this.showTournament = false,
    this.showSecretSanta = false,
    this.showPhotographer = false,
    this.showOrganizer = false,
    this.tournamentIndex,
    this.secretSantaIndex,
  });

  @override
  Widget build(BuildContext context) {
    final t = context.watch<TranslationsService>();
    final bg = OnesColors.surfaceWarm;
    var nextIndex = 2;
    final photographerIndex = showPhotographer ? nextIndex++ : null;
    final organizerIndex = showOrganizer ? nextIndex++ : null;
    final resolvedTournamentIndex =
        showTournament ? tournamentIndex ?? nextIndex : null;
    if (showTournament) nextIndex++;
    final resolvedSecretSantaIndex =
        showSecretSanta ? (secretSantaIndex ?? nextIndex) : null;
    return Container(
      padding: const EdgeInsets.all(4),
      decoration: BoxDecoration(
        color: Color.alphaBlend(OnesColors.black.withOpacity(0.04), bg),
        borderRadius: const BorderRadius.all(Radius.circular(12)),
      ),
      child: SingleChildScrollView(
        scrollDirection: Axis.horizontal,
        child: Row(
          children: [
            SizedBox(
              width: 106,
              child: _TabButton(
                key: galleryKey,
                label: t.translate(
                  'event_detail.tab_gallery',
                  fallback: 'Gallery',
                ),
                selected: index == 0,
                onTap: () => onChanged(0),
              ),
            ),
            const SizedBox(width: 4),
            SizedBox(
              width: 106,
              child: _TabButton(
                key: detailsKey,
                label: t.translate(
                  'event_detail.tab_details',
                  fallback: 'Details',
                ),
                selected: index == 1,
                onTap: () => onChanged(1),
              ),
            ),
            if (showPhotographer) ...[
              const SizedBox(width: 4),
              SizedBox(
                width: 106,
                child: _TabButton(
                  label: 'Fotógrafo',
                  selected: index == photographerIndex,
                  onTap: () => onChanged(photographerIndex!),
                ),
              ),
            ],
            if (showOrganizer) ...[
              const SizedBox(width: 4),
              SizedBox(
                width: 106,
                child: _TabButton(
                  label: 'Organizador',
                  selected: index == organizerIndex,
                  onTap: () => onChanged(organizerIndex!),
                ),
              ),
            ],
            if (showTournament) ...[
              const SizedBox(width: 4),
              SizedBox(
                width: 106,
                child: _TabButton(
                  label: 'Torneo',
                  selected: index == resolvedTournamentIndex,
                  onTap: () => onChanged(resolvedTournamentIndex!),
                ),
              ),
            ],
            if (showSecretSanta) ...[
              const SizedBox(width: 4),
              SizedBox(
                width: 106,
                child: _TabButton(
                  label: t.translate(
                    'event_detail.tab_secret_santa',
                    fallback: 'Amigo Secreto',
                  ),
                  selected: index == resolvedSecretSantaIndex,
                  onTap: () => onChanged(resolvedSecretSantaIndex!),
                ),
              ),
            ],
          ],
        ),
      ),
    );
  }
}

class _TabButton extends StatelessWidget {
  final String label;
  final bool selected;
  final VoidCallback onTap;

  const _TabButton({
    super.key,
    required this.label,
    required this.selected,
    required this.onTap,
  });

  @override
  Widget build(BuildContext context) {
    return InkWell(
      borderRadius: const BorderRadius.all(Radius.circular(12)),
      onTap: onTap,
      child: AnimatedContainer(
        duration: const Duration(milliseconds: 180),
        padding: const EdgeInsets.symmetric(vertical: 10),
        decoration: BoxDecoration(
          color: selected ? OnesColors.white : Colors.transparent,
          borderRadius: const BorderRadius.all(Radius.circular(12)),
          boxShadow: selected
              ? [
                  BoxShadow(
                    color: OnesColors.black.withOpacity(0.06),
                    blurRadius: 12,
                    offset: const Offset(0, 6),
                  ),
                ]
              : null,
        ),
        child: Text(
          label,
          textAlign: TextAlign.center,
          style: TextStyle(
            fontWeight: FontWeight.w800,
            color: selected ? OnesColors.purpleMid : Colors.black54,
          ),
        ),
      ),
    );
  }
}
