import 'package:flutter/material.dart';
import 'package:provider/provider.dart';

import '../../../../core/i18n/translations_service.dart';
import '../../../../core/ui/ones_colors.dart';
import '../../../invitations/presentation/invitations_controller.dart';
import '../../../tutorial/presentation/tutorial_keys.dart';
import '../../../tutorial/presentation/tutorial_controller.dart';
import '../pages/event_detail_page.dart';

class EventDetailHeader extends StatelessWidget {
  final String title;
  final String subtitle;
  final VoidCallback onBack;
  final VoidCallback? onBell;

  const EventDetailHeader({
    super.key,
    required this.title,
    required this.subtitle,
    required this.onBack,
    required this.onBell,
  });

  @override
  Widget build(BuildContext context) {
    final invitations = context.watch<InvitationsController>();
    final translations = context.watch<TranslationsService>();
    final unread = invitations.unreadCount;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Row(
          children: [
            IconButton(
              onPressed: onBack,
              tooltip: translations.translate(
                'event_detail.action_back',
                fallback: 'Volver',
              ),
              icon: const Icon(Icons.arrow_back, color: OnesColors.black),
            ),
            const SizedBox(width: 4),
            Expanded(
              child: Text(
                title,
                maxLines: 2,
                overflow: TextOverflow.ellipsis,
                style: Theme.of(context).textTheme.titleLarge?.copyWith(
                      fontWeight: FontWeight.w800,
                      letterSpacing: 0.2,
                      height: 1.1,
                    ),
              ),
            ),
          ],
        ),
        Padding(
          padding: const EdgeInsets.only(left: 52),
          child: Row(
            children: [
              Expanded(
                child: Text(
                  subtitle,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: Theme.of(context).textTheme.bodySmall?.copyWith(
                        color: OnesColors.black.withValues(alpha: 0.62),
                        fontWeight: FontWeight.w500,
                      ),
                ),
              ),
              IconButton(
                key: TutorialKeys.eventHelpIcon,
                tooltip: translations.translate(
                  'event_detail.action_help',
                  fallback: 'Ayuda',
                ),
                onPressed: () => TutorialController.instance.start(
                  context,
                  routeName: EventDetailPage.routeName,
                ),
                icon: const Icon(Icons.help_outline, color: OnesColors.black),
              ),
              if (onBell != null)
                Stack(
                  clipBehavior: Clip.none,
                  children: [
                    IconButton(
                      onPressed: onBell,
                      tooltip: translations.translate(
                        'event_detail.action_invitations',
                        fallback: 'Invitaciones',
                      ),
                      icon: const Icon(
                        Icons.notifications_none,
                        color: OnesColors.black,
                      ),
                    ),
                    if (unread > 0)
                      Positioned(
                        right: 10,
                        top: 10,
                        child: Container(
                          padding: const EdgeInsets.symmetric(
                            horizontal: 6,
                            vertical: 2,
                          ),
                          decoration: const BoxDecoration(
                            color: OnesColors.danger,
                            shape: BoxShape.circle,
                          ),
                          child: Text(
                            unread > 99 ? '99+' : unread.toString(),
                            style: const TextStyle(
                              color: OnesColors.white,
                              fontSize: 10,
                              fontWeight: FontWeight.w900,
                            ),
                          ),
                        ),
                      ),
                  ],
                ),
            ],
          ),
        ),
      ],
    );
  }
}
