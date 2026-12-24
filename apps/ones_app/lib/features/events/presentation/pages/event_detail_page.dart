import 'dart:async';
import 'dart:io';
import 'dart:typed_data';
import 'dart:math';
import 'dart:ui' as ui;

import 'package:cached_network_image/cached_network_image.dart';
import 'package:dio/dio.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter_cache_manager/flutter_cache_manager.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:provider/provider.dart';
import 'package:share_plus/share_plus.dart';
import 'package:file_picker/file_picker.dart';
import 'package:qr_flutter/qr_flutter.dart';

import '../../../../core/i18n/translations_service.dart';
import '../../../../core/utils/datetime_formatters.dart';
import '../../../../core/utils/share_utils.dart';
import '../../../../core/utils/validators.dart';
import '../../../../core/ui/ones_colors.dart';
import '../../../../core/ui/widgets/ones_text_field.dart';
import '../../../auth/presentation/auth_controller.dart';
import '../../../photos/presentation/pages/photo_viewer_page.dart';
import '../../../photos/adapters/api/event_photos_api.dart';
import '../../../photos/presentation/photo_processing_failure_overlay.dart';
import '../../../photos/presentation/photo_upload_status_badge.dart';
import '../../../photos/presentation/photos_gallery_controller.dart';
import '../../../photos/presentation/photos_upload_controller.dart';
import '../../../photos/presentation/photos_ws_controller.dart';
import '../../../photos/domain/event_photo.dart';
import '../../../photos/adapters/local/photo_storage.dart';
import '../../../photos/presentation/pages/photo_import_web_sheet.dart';
import '../../../photos/presentation/pages/photo_import_mobile_sheet.dart';
import '../event_cover_urls_controller.dart';
import '../../adapters/api/event_complements_api_repository.dart';
import '../../../tournament/presentation/tournament_tab_page.dart';
import '../../../secret_santa/presentation/secret_santa_tab_page.dart';
import '../events_controller.dart';
import '../widgets/gallery_grid_layout.dart';
import '../widgets/event_detail_details_widgets.dart';
import '../widgets/event_detail_header.dart';
import '../widgets/event_detail_tabs.dart';
import '../widgets/official_photo_star.dart';
import 'photo_capture_page.dart';
import 'photo_capture_web_page.dart';
import 'edit_event_page.dart';
import 'master_event_admin_page.dart';
import 'master_package_requests_page.dart';
import '../../../invitations/presentation/widgets/invitations_sheet.dart';
import '../../../professional_profiles/adapters/api/professional_profiles_api.dart';
import '../../../professional_profiles/presentation/event_professionals_tab.dart';
import '../../domain/event_exceptions.dart';
import '../../domain/events_repository.dart';
import '../../adapters/api/frames_api_repository.dart';
import '../../adapters/api/event_covers_api_repository.dart';
import '../../../tutorial/presentation/tutorial_keys.dart';
import '../../../tutorial/presentation/tutorial_controller.dart';
import '../../../tutorial/presentation/tutorial_store.dart';

const String _defaultEventCoverAsset = 'assets/branding/ones-logo.png';

class EventDetailPage extends StatefulWidget {
  static const routeName = '/events/detail';

  final String eventId;
  final String? initialPhotoId;
  final bool openTournamentTab;
  final bool openSecretSantaTab;

  const EventDetailPage({
    super.key,
    required this.eventId,
    this.initialPhotoId,
    this.openTournamentTab = false,
    this.openSecretSantaTab = false,
  });

  @override
  State<EventDetailPage> createState() => _EventDetailPageState();
}

class _EventDetailPageState extends State<EventDetailPage> {
  int _tabIndex = 0;
  bool _tournamentEnabled = false;
  bool _secretSantaEnabled = false;
  List<Map<String, dynamic>> _eventProfessionals = const [];
  final _searchController = TextEditingController();
  bool _openedInitialPhoto = false;
  bool _gallerySelecting = false;

  PhotosGalleryController? _galleryController;

  String? _lastLanguage;

  static const Set<String> _eventDetailRequiredKeys = {
    'event_detail.no_event',
    'event_detail.tab_gallery',
    'event_detail.tab_details',
    'event_detail.action_back',
    'event_detail.action_help',
    'event_detail.action_invitations',
    'event_detail.no_photos',
    'event_detail.action_refresh',
    'event_detail.error_loading_gallery',
    'event_detail.action_retry',
    'event_detail.filter_all',
    'event_detail.filter_shared',
    'event_detail.filter_mine',
    'event_detail.guests',
    'event_detail.action_clear',
    'event_detail.action_apply',
    'event_detail.photo_processing',
    'event_detail.processing',
    'event_detail.processing_failed',
    'event_detail.processing_retry',
    'event_detail.processing_retry_queued',
    'event_detail.processing_retrying',
    'event_detail.processing_upload_again',
    'event_detail.shared',
    'event_detail.guest',
    'event_detail.action_cancel',
    'event_detail.error_mix_shared_private',
    'event_detail.photos_unshared',
    'event_detail.photos_shared',
    'event_detail.error_update_failed',
    'event_detail.action_unshare',
    'event_detail.action_share',
    'event_detail.section_event_details',
    'event_detail.action_edit_tooltip',
    'event_detail.field_event_name',
    'event_detail.event_code',
    'event_detail.event_code_unavailable',
    'event_detail.field_location',
    'event_detail.field_starts',
    'event_detail.field_ends',
    'event_detail.field_description',
    'event_detail.section_frames',
    'event_detail.selected_frames',
    'event_detail.section_invite_guests',
    'event_detail.invite_by_link',
    'event_detail.link_disabled',
    'event_detail.copy_link',
    'event_detail.share_link',
    'event_detail.invite_link_copied',
    'event_detail.invite_link_update_failed',
    'event_detail.email_required_hint',
    'event_detail.action_invite',
    'event_detail.guests_title',
    'event_detail.error_enter_email',
    'event_detail.error_invalid_email',
    'event_detail.error_invite_failed',
    'event_detail.error_load_guests',
    'event_detail.no_guests_yet',
    'event_detail.guest_status_owner',
    'event_detail.guest_status_accepted',
    'event_detail.guest_status_rejected',
    'event_detail.guest_status_invited',
  };

  void _purgeFlutterImageCache() {
    final cache = PaintingBinding.instance.imageCache;
    cache.clear();
    cache.clearLiveImages();
  }

  @override
  void initState() {
    super.initState();
    _purgeFlutterImageCache();
    _lastLanguage = context.read<TranslationsService>().getCurrentLanguage();
    if (widget.openTournamentTab) {
      _tabIndex = 2;
      _tournamentEnabled = true;
    } else if (widget.openSecretSantaTab) {
      _tabIndex = 2;
    } else if (widget.initialPhotoId != null &&
        widget.initialPhotoId!.trim().isNotEmpty) {
      _tabIndex = 0;
    }
    final api = context.read<EventPhotosApi>();
    final auth = context.read<AuthController>();
    _galleryController = PhotosGalleryController(api: api)
      ..setIdToken(auth.idToken)
      ..prepare(eventId: widget.eventId);

    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      context.read<EventsController>().select(widget.eventId);
      _loadEventComplements();
      _loadEventProfessionals();
      context.read<TranslationsService>().ensurePageTranslations(
            page: 'event_detail',
            requiredKeys: _eventDetailRequiredKeys,
          );
      _galleryController?.refresh(eventId: widget.eventId);
      // Autodisparo primera vez en esta pantalla
      () async {
        final show = await TutorialStore().shouldShow(
          routeName: EventDetailPage.routeName,
        );
        if (show && mounted) {
          TutorialController.instance.start(
            context,
            routeName: EventDetailPage.routeName,
          );
        }
      }();
    });
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final token = context.read<AuthController>().idToken;
    _galleryController?.setIdToken(token);
  }

  @override
  void didUpdateWidget(covariant EventDetailPage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.eventId == widget.eventId) return;
    _purgeFlutterImageCache();
    final api = context.read<EventPhotosApi>();
    final auth = context.read<AuthController>();
    final next = PhotosGalleryController(api: api)
      ..setIdToken(auth.idToken)
      ..prepare(eventId: widget.eventId);
    final prev = _galleryController;

    _galleryController = next;
    _openedInitialPhoto = false;
    _gallerySelecting = false;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      context.read<EventsController>().select(widget.eventId);
      _loadEventComplements();
      prev?.dispose();
      next.refresh(eventId: widget.eventId);
    });
  }

  Future<void> _loadEventComplements({
    bool tournamentEnabledHint = false,
  }) async {
    try {
      final complements = await context
          .read<EventComplementsApiRepository>()
          .list(widget.eventId);
      final enabled = complements.any(
        (item) => item['id'] == 'tournament' && item['enabled'] == true,
      );
      final secretSanta = complements.any(
        (item) => item['id'] == 'secret-santa' && item['enabled'] == true,
      );
      if (!mounted) return;
      setState(() {
        _tournamentEnabled =
            enabled || tournamentEnabledHint || widget.openTournamentTab;
        _secretSantaEnabled = secretSanta || widget.openSecretSantaTab;
        _syncInitialComplementTab();
      });
    } catch (_) {
      if (!mounted) return;
      setState(() {
        _tournamentEnabled = tournamentEnabledHint || widget.openTournamentTab;
        _secretSantaEnabled = widget.openSecretSantaTab;
        _syncInitialComplementTab();
      });
    }
  }

  Future<void> _loadEventProfessionals() async {
    try {
      final professionals = await context
          .read<ProfessionalProfilesApi>()
          .listEventProfessionals(widget.eventId);
      if (!mounted) return;
      setState(() {
        _eventProfessionals = professionals;
        _syncInitialComplementTab();
      });
    } catch (_) {
      if (!mounted) return;
      setState(() => _eventProfessionals = const []);
    }
  }

  void _syncInitialComplementTab() {
    final professionalCount = _activeProfessionalCount;
    if (widget.openTournamentTab && _tournamentEnabled) {
      _tabIndex = 2 + professionalCount;
    } else if (widget.openSecretSantaTab && _secretSantaEnabled) {
      _tabIndex = 2 + professionalCount + (_tournamentEnabled ? 1 : 0);
    }
  }

  int get _activeProfessionalCount =>
      (_hasProfessionalRole('PHOTOGRAPHER') ? 1 : 0) +
      (_hasProfessionalRole('ORGANIZER') ? 1 : 0);

  bool _hasProfessionalRole(String role) => _eventProfessionals.any(
        (item) {
          final profile = item['profile'];
          return profile is Map && profile['role'] == role;
        },
      );

  @override
  void dispose() {
    _galleryController?.dispose();
    _galleryController = null;
    _searchController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final controller = context.watch<EventsController>();
    final auth = context.watch<AuthController>();
    final t = context.watch<TranslationsService>();

    final lang = t.getCurrentLanguage();
    if (_lastLanguage != lang) {
      _lastLanguage = lang;
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted) return;
        context.read<TranslationsService>().ensurePageTranslations(
              page: 'event_detail',
              requiredKeys: _eventDetailRequiredKeys,
            );
      });
    }
    final selected = controller.selected;
    final event =
        selected != null && selected.id == widget.eventId ? selected : null;
    final currentUserId = auth.user?.userId;

    final deepLinkPhotoId = widget.initialPhotoId;

    final size = MediaQuery.sizeOf(context);
    final horizontalPadding = size.width >= 520 ? 28.0 : 16.0;

    final showPhotographer = event != null &&
        !event.isMaster &&
        _hasProfessionalRole('PHOTOGRAPHER');
    final showOrganizer =
        event != null && !event.isMaster && _hasProfessionalRole('ORGANIZER');
    var nextProfessionalTab = 2;
    final photographerTabIndex =
        showPhotographer ? nextProfessionalTab++ : null;
    final organizerTabIndex = showOrganizer ? nextProfessionalTab++ : null;
    final tournamentTabIndex =
        _tournamentEnabled ? nextProfessionalTab++ : null;
    final secretSantaTabIndex =
        _secretSantaEnabled ? nextProfessionalTab : null;

    final galleryController = _galleryController;
    if (galleryController == null) return const SizedBox.shrink();

    return ChangeNotifierProvider<PhotosGalleryController>.value(
      value: galleryController,
      child: Consumer<PhotosGalleryController>(
        builder: (context, photos, _) {
          final eventReady = event != null;
          final photosReady =
              photos.currentEventId == widget.eventId && photos.loadedOnce;

          return Scaffold(
            backgroundColor: OnesColors.surfaceWarm,
            floatingActionButton: shouldShowEventPhotoActions(
              tabIndex: _tabIndex,
              tournamentEnabled: _tournamentEnabled,
              secretSantaEnabled: _secretSantaEnabled,
              photographerEnabled: showPhotographer,
              organizerEnabled: showOrganizer,
            )
                ? AnimatedPadding(
                    duration: const Duration(milliseconds: 200),
                    padding:
                        EdgeInsets.only(bottom: _gallerySelecting ? 68.0 : 0.0),
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        // Upload/import photos FAB (top)
                        FloatingActionButton(
                          heroTag: 'event-photo-import',
                          backgroundColor: OnesColors.purpleMid,
                          foregroundColor: OnesColors.white,
                          onPressed:
                              event == null || !eventReady || !photosReady
                                  ? null
                                  : () async {
                                      final result =
                                          await showModalBottomSheet<bool>(
                                        context: context,
                                        isScrollControlled: true,
                                        builder: (ctx) {
                                          final content = kIsWeb
                                              ? PhotoImportWebSheet(
                                                  eventId: event.id)
                                              : PhotoImportMobileSheet(
                                                  eventId: event.id);
                                          return SafeArea(child: content);
                                        },
                                      );
                                      if (result == true && context.mounted) {
                                        await context
                                            .read<PhotosUploadController>()
                                            .refreshActiveForEvent(
                                                eventId: event.id);
                                        if (!context.mounted) return;
                                        await context
                                            .read<PhotosGalleryController>()
                                            .refresh(eventId: event.id);
                                      }
                                    },
                          child: const Icon(Icons.file_upload_outlined),
                        ),
                        const SizedBox(height: 12),
                        // Camera capture FAB (bottom)
                        FloatingActionButton(
                          heroTag: 'event-photo-camera',
                          backgroundColor: OnesColors.purpleMid,
                          foregroundColor: OnesColors.white,
                          onPressed: event == null ||
                                  !eventReady ||
                                  !photosReady
                              ? null
                              : () async {
                                  await Navigator.of(context).push(
                                    MaterialPageRoute(
                                      builder: (_) => kIsWeb
                                          ? PhotoCaptureWebPage(
                                              eventId: event.id,
                                              frameIds: event.frameIds,
                                            )
                                          : PhotoCapturePage(
                                              eventId: event.id,
                                              frameIds: event.frameIds,
                                            ),
                                    ),
                                  );
                                  if (!context.mounted) return;
                                  await context
                                      .read<PhotosUploadController>()
                                      .refreshActiveForEvent(eventId: event.id);
                                  if (!context.mounted) return;
                                  await context
                                      .read<PhotosGalleryController>()
                                      .refresh(eventId: event.id);
                                },
                          child: const Icon(Icons.photo_camera),
                        ),
                      ],
                    ),
                  )
                : null,
            body: SafeArea(
              child: event == null
                  ? controller.selectedError == null
                      ? const Center(child: CircularProgressIndicator())
                      : Center(
                          child: Padding(
                            padding: EdgeInsets.all(horizontalPadding),
                            child: Column(
                              mainAxisSize: MainAxisSize.min,
                              children: [
                                Text(
                                  '${t.translate('event_detail.no_event', fallback: 'No event')} (error: ${controller.selectedError})',
                                  textAlign: TextAlign.center,
                                ),
                                const SizedBox(height: 12),
                                FilledButton.tonal(
                                  onPressed: () =>
                                      controller.select(widget.eventId),
                                  child: Text(
                                    t.translate(
                                      'event_detail.action_retry',
                                      fallback: 'Reintentar',
                                    ),
                                  ),
                                ),
                              ],
                            ),
                          ),
                        )
                  : !photosReady
                      ? const Center(child: CircularProgressIndicator())
                      : Column(
                          children: [
                            ColoredBox(
                              color: OnesColors.surfaceWarm,
                              child: Column(
                                mainAxisSize: MainAxisSize.min,
                                children: [
                                  Padding(
                                    padding: EdgeInsets.fromLTRB(
                                        horizontalPadding,
                                        6,
                                        horizontalPadding,
                                        10),
                                    child: EventDetailHeader(
                                      title: event.title,
                                      subtitle: _eventSubtitle(
                                          event.startAt, event.location),
                                      onBack: () => Navigator.of(context).pop(),
                                      onBell: event.isMaster
                                          ? null
                                          : () => showInvitationsSheet(context),
                                    ),
                                  ),
                                  if (event.isMaster && auth.isAdmin)
                                    Padding(
                                      padding: EdgeInsets.symmetric(
                                        horizontal: horizontalPadding,
                                      ),
                                      child: SizedBox(
                                        width: double.infinity,
                                        child: OutlinedButton.icon(
                                          icon: const Icon(Icons.tune),
                                          label: const Text(
                                              'Administrar carrera oficial'),
                                          onPressed: () async {
                                            final changed =
                                                await Navigator.of(context)
                                                    .push<bool>(
                                              MaterialPageRoute(
                                                builder: (_) =>
                                                    MasterEventAdminPage(
                                                  event: event,
                                                ),
                                              ),
                                            );
                                            if (changed == true &&
                                                context.mounted) {
                                              await controller.select(event.id);
                                            }
                                          },
                                        ),
                                      ),
                                    ),
                                  if (event.isClone &&
                                      auth.user?.userId == event.ownerId &&
                                      event.masterEventId != null)
                                    Padding(
                                      padding: EdgeInsets.symmetric(
                                        horizontal: horizontalPadding,
                                      ),
                                      child: SizedBox(
                                        width: double.infinity,
                                        child: OutlinedButton.icon(
                                          icon: const Icon(Icons
                                              .confirmation_number_outlined),
                                          label: const Text(
                                              'Solicitar fotos oficiales'),
                                          onPressed: () {
                                            Navigator.of(context).push<void>(
                                              MaterialPageRoute(
                                                builder: (_) =>
                                                    MasterPackageRequestsPage(
                                                  cloneEventId: event.id,
                                                  masterEventId:
                                                      event.masterEventId!,
                                                  packageName:
                                                      event.packageName ??
                                                          'Paquete oficial',
                                                  packagePrice:
                                                      event.packagePrice ?? '',
                                                  packageCurrency:
                                                      event.packageCurrency ??
                                                          '',
                                                ),
                                              ),
                                            );
                                          },
                                        ),
                                      ),
                                    ),
                                  Padding(
                                    padding: EdgeInsets.symmetric(
                                        horizontal: horizontalPadding),
                                    child: EventDetailTabs(
                                      index: _tabIndex,
                                      onChanged: (i) =>
                                          setState(() => _tabIndex = i),
                                      showTournament: _tournamentEnabled,
                                      showSecretSanta: _secretSantaEnabled,
                                      showPhotographer: showPhotographer,
                                      showOrganizer: showOrganizer,
                                      tournamentIndex: tournamentTabIndex,
                                      secretSantaIndex: secretSantaTabIndex,
                                      galleryKey: TutorialKeys.eventTabGallery,
                                      detailsKey: TutorialKeys.eventTabDetails,
                                    ),
                                  ),
                                  const SizedBox(height: 12),
                                ],
                              ),
                            ),
                            Expanded(
                              child: ClipRect(
                                child: _tabIndex == 0
                                    ? _GalleryTab(
                                        key: ValueKey(
                                            'gallery:${widget.eventId}'),
                                        eventId: widget.eventId,
                                        currentUserId: currentUserId,
                                        isOwner:
                                            auth.user?.userId == event.ownerId,
                                        searchController: _searchController,
                                        initialPhotoId: deepLinkPhotoId,
                                        openedInitialPhoto: _openedInitialPhoto,
                                        onOpenedInitialPhoto: () {
                                          if (_openedInitialPhoto) return;
                                          setState(() {
                                            _openedInitialPhoto = true;
                                          });
                                        },
                                        onSelectionChanged: (selecting) {
                                          if (_gallerySelecting == selecting)
                                            return;
                                          setState(() {
                                            _gallerySelecting = selecting;
                                          });
                                        },
                                      )
                                    : showPhotographer &&
                                            _tabIndex == photographerTabIndex
                                        ? EventProfessionalsTab(
                                            key: ValueKey(
                                                'event-photographers:${widget.eventId}'),
                                            professionals: _eventProfessionals,
                                            role: 'PHOTOGRAPHER',
                                          )
                                        : showOrganizer &&
                                                _tabIndex == organizerTabIndex
                                            ? EventProfessionalsTab(
                                                key: ValueKey(
                                                    'event-organizers:${widget.eventId}'),
                                                professionals:
                                                    _eventProfessionals,
                                                role: 'ORGANIZER',
                                              )
                                            : tournamentTabIndex != null &&
                                                    _tabIndex ==
                                                        tournamentTabIndex
                                                ? TournamentTabPage(
                                                    key: ValueKey(
                                                        'tournament:${widget.eventId}'),
                                                    eventId: widget.eventId,
                                                  )
                                                : secretSantaTabIndex != null &&
                                                        _tabIndex ==
                                                            secretSantaTabIndex
                                                    ? SecretSantaTabPage(
                                                        key: ValueKey(
                                                            'secret-santa:${widget.eventId}:${auth.user?.userId}'),
                                                        eventId: widget.eventId,
                                                        ownerId: event.ownerId,
                                                        currentUserId:
                                                            auth.user?.userId ??
                                                                '',
                                                      )
                                                    : Padding(
                                                        padding: EdgeInsets
                                                            .symmetric(
                                                                horizontal:
                                                                    horizontalPadding),
                                                        child: _DetailsTab(
                                                          eventId: event.id,
                                                          reloadComplements:
                                                              (enabled) =>
                                                                  _loadEventComplements(
                                                            tournamentEnabledHint:
                                                                enabled,
                                                          ),
                                                          coverKey:
                                                              event.coverKey,
                                                          title: event.title,
                                                          eventType:
                                                              event.objective,
                                                          startAt:
                                                              event.startAt,
                                                          endAt: event.endAt,
                                                          location:
                                                              event.location,
                                                          frameIds:
                                                              event.frameIds,
                                                          isOwner: auth.user
                                                                  ?.userId ==
                                                              event.ownerId,
                                                          onProfessionalsChanged:
                                                              _loadEventProfessionals,
                                                          allowGuestInvites: event
                                                              .allowGuestInvites,
                                                          isMaster:
                                                              event.isMaster,
                                                          inviteLinkEnabled: event
                                                              .inviteLinkEnabled,
                                                          eventCode:
                                                              event.eventCode,
                                                        ),
                                                      ),
                              ),
                            ),
                          ],
                        ),
            ),
          );
        },
      ),
    );
  }
}

String _eventSubtitle(DateTime startAt, String location) {
  final date = formatMonthDayYear(startAt.toLocal());
  final loc = location.trim().isEmpty ? '-' : location.trim();
  return '$date ÔÇó $loc';
}

class _GalleryTab extends StatefulWidget {
  final String eventId;
  final String? currentUserId;
  final bool isOwner;
  final TextEditingController searchController;
  final String? initialPhotoId;
  final bool openedInitialPhoto;
  final Function onOpenedInitialPhoto;
  final void Function(bool selecting)? onSelectionChanged;

  const _GalleryTab({
    super.key,
    required this.eventId,
    required this.currentUserId,
    required this.isOwner,
    required this.searchController,
    this.initialPhotoId,
    required this.openedInitialPhoto,
    required this.onOpenedInitialPhoto,
    this.onSelectionChanged,
  });

  @override
  State<_GalleryTab> createState() => _GalleryTabState();
}

class _GalleryTabState extends State<_GalleryTab> {
  bool _selecting = false;
  final Set<String> _selectedIds = {};
  bool _selectionTutorialShown = false;

  final ScrollController _gridScrollController = ScrollController();

  int _autoFillLoadMoreAttempts = 0;
  String? _autoFillEventId;

  Future<List<EventGuest>>? _guestsFuture;

  late final List<Color> _badgePalette;
  final Map<String, Color> _badgeColorByIdentity = {};
  int _nextBadgeColorIndex = 0;

  PhotosWsController? _ws;
  Timer? _wsDebounce;
  Timer? _processingRecheckTimer;

  PhotoStorage? _photoStorage;
  PhotosGalleryController? _galleryController;
  PhotosUploadController? _uploader;
  bool _localQueueLoaded = false;

  Color _badgeColorForIdentity(String identity) {
    final trimmed = identity.trim();
    if (trimmed.isEmpty) {
      return _badgePalette.isEmpty ? OnesColors.purpleMid : _badgePalette.first;
    }

    final existing = _badgeColorByIdentity[trimmed];
    if (existing != null) return existing;

    final palette = _badgePalette;
    if (palette.isEmpty) return OnesColors.purpleMid;

    final idx = _nextBadgeColorIndex % palette.length;
    _nextBadgeColorIndex++;
    final c = palette[idx];
    _badgeColorByIdentity[trimmed] = c;
    return c;
  }

  Color _badgeTextColor(Color bg) {
    return bg.computeLuminance() > 0.55 ? Colors.black : Colors.white;
  }

  bool _urlBelongsToEvent(String url, String eventId) {
    if (url.isEmpty) return false;
    final trimmed = eventId.trim();
    if (trimmed.isEmpty) return false;

    final parsed = Uri.tryParse(url);
    final path = parsed?.path ?? url;
    final decoded = Uri.decodeFull(path);

    return decoded.contains('/eventos/$trimmed/') ||
        decoded.contains('eventos/$trimmed/');
  }

  void _maybeLoadMore() {
    if (!mounted) return;
    if (!_gridScrollController.hasClients) return;

    final controller = context.read<PhotosGalleryController>();

    if (controller.loading || !controller.hasMore) return;

    final pos = _gridScrollController.position;
    final threshold =
        (pos.viewportDimension * 2.0).clamp(1200.0, 3500.0).toDouble();
    final nearBottom = pos.extentAfter < threshold;
    if (!nearBottom) return;

    controller.loadMore(eventId: widget.eventId);
  }

  @override
  void initState() {
    super.initState();
    _gridScrollController.addListener(_maybeLoadMore);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      final ws = context.read<PhotosWsController>();
      _ws = ws;
      ws.onPhotoReady = _onWsPhotoReady;
      ws.onPhotoDateResolved = _onWsPhotoDateResolved;
      ws.subscribe(eventId: widget.eventId);
      unawaited(ws.connect());
      setState(() {
        _guestsFuture =
            context.read<EventsRepository>().listEventGuestsV2(widget.eventId);
      });
    });

    final palette = <Color>[
      Colors.blue,
      Colors.indigo,
      Colors.deepPurple,
      Colors.purple,
      Colors.pink,
      Colors.red,
      Colors.deepOrange,
      Colors.orange,
      Colors.teal,
      Colors.green,
      Colors.lightGreen,
      Colors.cyan,
    ];

    palette.shuffle(Random());
    _badgePalette = palette;
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _photoStorage ??= context.read<PhotoStorage>();
    _galleryController ??= context.read<PhotosGalleryController>();
    _uploader ??= context.read<PhotosUploadController>();
    if (!_localQueueLoaded) {
      _localQueueLoaded = true;
      unawaited(
        _uploader!.refreshActiveForEvent(eventId: widget.eventId),
      );
    }
  }

  @override
  void didUpdateWidget(covariant _GalleryTab oldWidget) {
    super.didUpdateWidget(oldWidget);

    final eventChanged = oldWidget.eventId != widget.eventId;
    final userChanged = oldWidget.currentUserId != widget.currentUserId;
    if (!eventChanged && !userChanged) return;

    if (eventChanged) {
      _localQueueLoaded = true;
      _autoFillEventId = null;
      _autoFillLoadMoreAttempts = 0;
      if (_gridScrollController.hasClients) {
        _gridScrollController.jumpTo(0);
      }
      unawaited(
        context
            .read<PhotosUploadController>()
            .refreshActiveForEvent(eventId: widget.eventId),
      );
    }

    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;

      setState(() {
        _selecting = false;
        _selectedIds.clear();
        _badgeColorByIdentity.clear();
        _nextBadgeColorIndex = 0;
        _guestsFuture =
            context.read<EventsRepository>().listEventGuestsV2(widget.eventId);
      });

      final ws = _ws ?? context.read<PhotosWsController>();
      _ws = ws;
      ws.onPhotoReady = _onWsPhotoReady;
      ws.onPhotoDateResolved = _onWsPhotoDateResolved;
      if (eventChanged) {
        ws.unsubscribe(eventId: oldWidget.eventId);
      }
      ws.subscribe(eventId: widget.eventId);
      unawaited(ws.connect());
    });
  }

  @override
  void dispose() {
    _wsDebounce?.cancel();
    _wsDebounce = null;
    _processingRecheckTimer?.cancel();
    _processingRecheckTimer = null;

    _gridScrollController.removeListener(_maybeLoadMore);
    _gridScrollController.dispose();

    final ws = _ws;
    if (ws != null) {
      ws.unsubscribe(eventId: widget.eventId);
      if (ws.onPhotoReady == _onWsPhotoReady) {
        ws.onPhotoReady = null;
      }
      if (ws.onPhotoDateResolved == _onWsPhotoDateResolved) {
        ws.onPhotoDateResolved = null;
      }
    }

    // Limpiar fotos locales del evento
    final storage = _photoStorage;
    if (!kIsWeb && storage != null) {
      final uploader = _uploader;
      if (uploader != null) {
        unawaited(() async {
          final hasActive = await uploader.db.hasActiveForEvent(
            eventId: widget.eventId,
          );
          if (!hasActive) {
            await storage.deleteEventPhotos(eventId: widget.eventId);
          }
        }());
      }
    }

    // Limpiar cache de fotos remotas del evento
    _clearEventImageCache();

    super.dispose();
  }

  void _clearEventImageCache() {
    final controller = _galleryController;
    final items = controller?.items ?? const <EventPhoto>[];

    for (final photo in items) {
      final pid = photo.photoId.trim();
      if (pid.isEmpty) continue;
      DefaultCacheManager().removeFile('${widget.eventId}:$pid:s');
      DefaultCacheManager().removeFile('${widget.eventId}:$pid:m');
    }
  }

  int _computePhotoGridCrossAxisCount(BuildContext context) {
    return eventPhotoGridColumns(MediaQuery.sizeOf(context).width);
  }

  void _onWsPhotoReady(String eventId, String photoId) {
    if (!mounted) return;
    if (eventId != widget.eventId) return;

    // Skip refresh if the photo is already in the gallery with thumbnails ready.
    final gallery = context.read<PhotosGalleryController>();
    if (gallery.currentEventId == widget.eventId) {
      final existing =
          gallery.items.where((p) => p.photoId == photoId).firstOrNull;
      if (existing != null) {
        final status = existing.status.trim().toLowerCase();
        final hasThumb =
            existing.smallUrl != null && existing.smallUrl!.trim().isNotEmpty;
        if (status == 'ready' || hasThumb) return;
      }
    }

    _wsDebounce?.cancel();
    _wsDebounce = Timer(const Duration(milliseconds: 350), () {
      if (!mounted) return;
      context.read<PhotosGalleryController>().refresh(eventId: widget.eventId);
    });
  }

  void _onWsPhotoDateResolved(String eventId, String photoId) {
    if (!mounted || eventId != widget.eventId) return;
    _wsDebounce?.cancel();
    _wsDebounce = Timer(const Duration(milliseconds: 350), () {
      if (!mounted) return;
      context
          .read<PhotosGalleryController>()
          .refreshAfterDateResolution(eventId: widget.eventId);
    });
  }

  void _exitSelectionMode() {
    if (!_selecting && _selectedIds.isEmpty) return;
    setState(() {
      _selecting = false;
      _selectedIds.clear();
    });
    widget.onSelectionChanged?.call(false);
  }

  Widget _buildTopSelectionActionsBar(
      BuildContext context, PhotosGalleryController controller) {
    final t = context.read<TranslationsService>();
    final selected = controller.items
        .where((it) => _selectedIds.contains(it.photoId))
        .toList(growable: false);
    final anyShared = selected.any((it) => it.shared);
    final anyNotShared = selected.any((it) => !it.shared);
    final me = widget.currentUserId;
    final allOwnUnshared = _selectedIds.isNotEmpty &&
        !anyShared &&
        me != null &&
        selected.every((it) => it.guestId == me);

    Text _lbl(String key, String fb, {Color? color}) => Text(
          t.translate(key, fallback: fb),
          style: TextStyle(
            color: color ?? OnesColors.black,
            fontSize: 10,
            fontWeight: FontWeight.w800,
            height: 1.1,
          ),
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          textAlign: TextAlign.center,
        );

    return Row(
      children: [
        Expanded(
          child: OutlinedButton(
            onPressed: controller.loading ? null : _exitSelectionMode,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                const Icon(Icons.close),
                const SizedBox(height: 2),
                _lbl('event_detail.action_cancel', 'Cancelar'),
              ],
            ),
          ),
        ),
        const SizedBox(width: 8),
        Expanded(
          child: FilledButton(
            style: FilledButton.styleFrom(
              backgroundColor: OnesColors.purpleMid,
              foregroundColor: OnesColors.white,
            ),
            onPressed: (controller.loading || _selectedIds.isEmpty)
                ? null
                : () async {
                    final messenger = ScaffoldMessenger.of(context);
                    final ids = _selectedIds.toList(growable: false);

                    if (anyShared && anyNotShared) {
                      messenger.showSnackBar(
                        SnackBar(
                          content: Text(
                            t.translate(
                              'event_detail.error_mix_shared_private',
                              fallback:
                                  'No puedes mezclar fotos compartidas y privadas.',
                            ),
                          ),
                        ),
                      );
                      return;
                    }

                    try {
                      if (anyShared) {
                        await context
                            .read<PhotosGalleryController>()
                            .unsharePhotos(
                              eventId: widget.eventId,
                              photoIds: ids,
                            );
                        if (!mounted) return;
                        messenger.showSnackBar(
                          SnackBar(
                            content: Text(
                              t.translate('event_detail.photos_unshared',
                                  fallback: 'Fotos descompartidas.'),
                            ),
                          ),
                        );
                      } else {
                        await context
                            .read<PhotosGalleryController>()
                            .sharePhotos(
                              eventId: widget.eventId,
                              photoIds: ids,
                            );
                        if (!mounted) return;
                        messenger.showSnackBar(
                          SnackBar(
                            content: Text(
                              t.translate('event_detail.photos_shared',
                                  fallback: 'Fotos compartidas.'),
                            ),
                          ),
                        );
                      }
                      _exitSelectionMode();
                    } catch (e) {
                      if (!mounted) return;
                      messenger.showSnackBar(
                        SnackBar(
                          content: Text(
                            '${t.translate('event_detail.error_update_failed', fallback: 'No se pudo actualizar')}: $e',
                          ),
                        ),
                      );
                    }
                  },
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                anyShared && !anyNotShared
                    ? const Icon(Icons.remove_circle_outline)
                    : const Icon(Icons.ios_share_outlined),
                const SizedBox(height: 2),
                _lbl(
                  anyShared && !anyNotShared
                      ? 'event_detail.action_unshare'
                      : 'event_detail.action_share',
                  anyShared && !anyNotShared ? 'Quitar' : 'Compartir',
                  color: OnesColors.white,
                ),
              ],
            ),
          ),
        ),
        const SizedBox(width: 8),
        Expanded(
          child: FilledButton.tonal(
            onPressed: (controller.loading || _selectedIds.length != 1)
                ? null
                : () async {
                    final messenger = ScaffoldMessenger.of(context);
                    final pid = _selectedIds.first;
                    try {
                      final covers = context.read<EventCoversApiRepository>();
                      final authc = context.read<AuthController>();
                      covers.setIdToken(authc.idToken);
                      await covers.setFromPhoto(
                          eventId: widget.eventId, photoId: pid);
                      if (!mounted) return;
                      context
                          .read<EventCoverUrlsController>()
                          .invalidate(widget.eventId);
                      await context
                          .read<EventsController>()
                          .select(widget.eventId);
                      if (!mounted) return;
                      _exitSelectionMode();
                      messenger.showSnackBar(
                        SnackBar(
                            content: Text(t.translate(
                                'event_detail.cover_updated',
                                fallback: 'Cover actualizado'))),
                      );
                    } catch (e) {
                      if (!mounted) return;
                      messenger.showSnackBar(
                        SnackBar(
                            content: Text(
                                '${t.translate('common.error', fallback: 'Error')}: $e')),
                      );
                    }
                  },
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                const Icon(Icons.wallpaper_outlined),
                const SizedBox(height: 2),
                _lbl('event_detail.action_use_as_cover', 'Usar cover'),
              ],
            ),
          ),
        ),
        const SizedBox(width: 8),
        Expanded(
          child: FilledButton(
            style: FilledButton.styleFrom(
              backgroundColor: Colors.red.shade700,
              foregroundColor: OnesColors.white,
            ),
            onPressed: (controller.loading || !allOwnUnshared)
                ? null
                : () async {
                    final messenger = ScaffoldMessenger.of(context);
                    final ids = _selectedIds.toList(growable: false);
                    final confirmed = await showDialog<bool>(
                      context: context,
                      builder: (ctx) => AlertDialog(
                        title: Text(t.translate(
                            'event_detail.delete_confirm_title',
                            fallback: 'Eliminar fotos')),
                        content: Text(t.translate(
                            'event_detail.delete_confirm_body',
                            fallback:
                                '¿Eliminar ${ids.length} foto(s)? Esta acción no se puede deshacer.')),
                        actions: [
                          TextButton(
                            onPressed: () => Navigator.of(ctx).pop(false),
                            child: Text(t.translate(
                                'event_detail.action_cancel',
                                fallback: 'Cancelar')),
                          ),
                          FilledButton(
                            style: FilledButton.styleFrom(
                                backgroundColor: Colors.red.shade700),
                            onPressed: () => Navigator.of(ctx).pop(true),
                            child: Text(t.translate(
                                'event_detail.action_delete',
                                fallback: 'Eliminar')),
                          ),
                        ],
                      ),
                    );
                    if (confirmed != true) return;
                    try {
                      await context
                          .read<PhotosGalleryController>()
                          .deletePhotos(
                            eventId: widget.eventId,
                            photoIds: ids,
                          );
                      if (!mounted) return;
                      _exitSelectionMode();
                      messenger.showSnackBar(
                        SnackBar(
                          content: Text(t.translate(
                              'event_detail.photos_deleted',
                              fallback: 'Fotos eliminadas.')),
                        ),
                      );
                    } catch (e) {
                      if (!mounted) return;
                      messenger.showSnackBar(
                        SnackBar(
                          content: Text(
                            '${t.translate('event_detail.error_update_failed', fallback: 'No se pudo eliminar')}: $e',
                          ),
                        ),
                      );
                    }
                  },
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                const Icon(Icons.delete_outline),
                const SizedBox(height: 2),
                _lbl('event_detail.action_delete', 'Eliminar',
                    color: OnesColors.white),
              ],
            ),
          ),
        ),
      ],
    );
  }

  bool _canSelect(String photoOwnerId) {
    final me = widget.currentUserId;
    if (widget.isOwner) return true;
    if (me == null || me.isEmpty) return false;
    return photoOwnerId == me;
  }

  Future<void> _retryPhotoProcessing(
    PhotosGalleryController gallery,
    EventPhoto photo,
    TranslationsService t,
  ) async {
    try {
      await gallery.retryProcessing(eventId: widget.eventId, photo: photo);
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(t.translate(
            'event_detail.processing_retry_queued',
            fallback: 'Reintento en cola',
          )),
        ),
      );
    } catch (_) {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(t.translate(
            'event_detail.error_update_failed',
            fallback: 'No se pudo solicitar el reintento',
          )),
        ),
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    final controller = context.watch<PhotosGalleryController>();
    final uploader = context.watch<PhotosUploadController>();
    final t = context.watch<TranslationsService>();

    final isCurrentEvent = controller.currentEventId == widget.eventId;
    final remoteItems =
        isCurrentEvent ? controller.items : const <EventPhoto>[];

    final deepLinkPhotoId = widget.initialPhotoId;
    if (!widget.openedInitialPhoto &&
        deepLinkPhotoId != null &&
        deepLinkPhotoId.trim().isNotEmpty &&
        remoteItems.isNotEmpty) {
      final idx =
          remoteItems.indexWhere((it) => it.photoId == deepLinkPhotoId.trim());
      if (idx >= 0) {
        WidgetsBinding.instance.addPostFrameCallback((_) {
          if (!mounted) return;
          if (widget.openedInitialPhoto) return;
          widget.onOpenedInitialPhoto();
          final gallery = context.read<PhotosGalleryController>();
          Navigator.of(context).push(
            MaterialPageRoute(
              builder: (_) =>
                  ChangeNotifierProvider<PhotosGalleryController>.value(
                value: gallery,
                child: PhotoViewerPage(
                  eventId: widget.eventId,
                  initialIndex: idx,
                  currentUserId: widget.currentUserId,
                ),
              ),
            ),
          );
        });
      }
    }
    final remoteById = <String, EventPhoto>{
      for (final it in remoteItems) it.photoId: it,
    };

    DateTime parseIso(String s) {
      try {
        return DateTime.parse(s).toUtc();
      } catch (_) {
        return DateTime.fromMillisecondsSinceEpoch(0, isUtc: true);
      }
    }

    final localActive = uploader.activeByEvent(widget.eventId);
    final localPathById = <String, String>{};
    final localCreatedAtById = <String, DateTime>{};
    final localById = <String, dynamic>{};
    for (final it in localActive) {
      if (it.photoId.isEmpty) continue;
      if (it.localPath.isEmpty) continue;
      localPathById[it.photoId] = it.localPath;
      localCreatedAtById[it.photoId] = parseIso(it.createdAt);
      localById[it.photoId] = it;
    }

    if (localActive.isNotEmpty && remoteItems.isNotEmpty) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted) return;
        unawaited(uploader.reconcileReadyPhotos(
          eventId: widget.eventId,
          photos: remoteItems,
        ));
      });
    }

    final allPhotoIds = <String>{
      ...remoteById.keys,
      ...localPathById.keys,
    };

    final mergedIds = allPhotoIds.toList(growable: false);
    mergedIds.sort((a, b) {
      final da = remoteById[a]?.createdAt ?? localCreatedAtById[a];
      final db = remoteById[b]?.createdAt ?? localCreatedAtById[b];

      final safeA = da ?? DateTime.fromMillisecondsSinceEpoch(0, isUtc: true);
      final safeB = db ?? DateTime.fromMillisecondsSinceEpoch(0, isUtc: true);
      return safeB.compareTo(safeA);
    });

    if (!isCurrentEvent || (!controller.loadedOnce && localPathById.isEmpty)) {
      return const Center(child: CircularProgressIndicator());
    }

    // Schedule a one-shot recheck for photos that are still processing
    // (no smallUrl yet). Fires 8 s after load; safe because refresh() now
    // merges instead of replacing, so pagination is preserved.
    if (isCurrentEvent && controller.loadedOnce && !controller.loading) {
      final hasProcessing = remoteItems.any((p) {
        final s = p.status.trim().toLowerCase();
        final noThumb = p.smallUrl == null || p.smallUrl!.trim().isEmpty;
        return noThumb &&
            (s == 'processing' || s == 'uploaded' || s == 'retrying');
      });
      if (hasProcessing && _processingRecheckTimer == null) {
        _processingRecheckTimer = Timer(const Duration(seconds: 8), () {
          _processingRecheckTimer = null;
          if (!mounted) return;
          final g = context.read<PhotosGalleryController>();
          if (!g.loading && g.currentEventId == widget.eventId) {
            g.refresh(eventId: widget.eventId);
          }
        });
      } else if (!hasProcessing) {
        _processingRecheckTimer?.cancel();
        _processingRecheckTimer = null;
      }
    }

    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      if (!isCurrentEvent) return;
      if (!controller.loadedOnce) return;
      if (controller.loading) return;
      if (!controller.hasMore) return;

      if (_autoFillEventId != widget.eventId) {
        _autoFillEventId = widget.eventId;
        _autoFillLoadMoreAttempts = 0;
      }
      if (_autoFillLoadMoreAttempts >= 4) return;

      if (!_gridScrollController.hasClients) return;
      final pos = _gridScrollController.position;
      final canScroll = pos.maxScrollExtent > 0;
      if (!canScroll) {
        _autoFillLoadMoreAttempts++;
        controller.loadMore(eventId: widget.eventId);
      }
    });

    if (controller.loading && remoteItems.isEmpty && localPathById.isEmpty) {
      return const Center(child: CircularProgressIndicator());
    }

    if (isCurrentEvent &&
        controller.loadedOnce &&
        !controller.loading &&
        controller.error == null &&
        remoteItems.isEmpty &&
        localPathById.isEmpty) {
      return Center(
        child: Padding(
          padding: const EdgeInsets.all(24),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              Text(
                t.translate(
                  'event_detail.no_photos',
                  fallback: 'A├║n no hay fotos en este evento.',
                ),
                textAlign: TextAlign.center,
                style: const TextStyle(fontWeight: FontWeight.w800),
              ),
              const SizedBox(height: 12),
              FilledButton.tonal(
                onPressed: () => controller.refresh(eventId: widget.eventId),
                child: Text(
                  t.translate(
                    'event_detail.action_refresh',
                    fallback: 'Actualizar',
                  ),
                ),
              ),
            ],
          ),
        ),
      );
    }

    if (controller.error != null &&
        controller.items.isEmpty &&
        localPathById.isEmpty) {
      return Center(
        child: Padding(
          padding: const EdgeInsets.all(24),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              Text(
                '${t.translate('event_detail.error_loading_gallery', fallback: 'Error cargando galer├¡a')}: ${controller.error}',
                textAlign: TextAlign.center,
                style: const TextStyle(fontWeight: FontWeight.w700),
              ),
              const SizedBox(height: 12),
              FilledButton.tonal(
                onPressed: () => controller.refresh(eventId: widget.eventId),
                child: Text(
                  t.translate(
                    'event_detail.action_retry',
                    fallback: 'Reintentar',
                  ),
                ),
              ),
            ],
          ),
        ),
      );
    }

    return Stack(
      children: [
        Column(
          children: [
            ColoredBox(
              color: OnesColors.surfaceWarm,
              child: Padding(
                padding: const EdgeInsets.fromLTRB(12, 10, 12, 8),
                child: _selecting
                    ? Container(
                        padding: const EdgeInsets.symmetric(
                            horizontal: 8, vertical: 6),
                        decoration: BoxDecoration(
                          color: OnesColors.white,
                          borderRadius:
                              const BorderRadius.all(Radius.circular(12)),
                        ),
                        child:
                            _buildTopSelectionActionsBar(context, controller),
                      )
                    : Row(
                        children: [
                          Expanded(
                            child: SegmentedButton<PhotosGalleryFilter>(
                              segments: <ButtonSegment<PhotosGalleryFilter>>[
                                ButtonSegment(
                                  value: PhotosGalleryFilter.all,
                                  label: KeyedSubtree(
                                    key: TutorialKeys.eventFilterAll,
                                    child: Tooltip(
                                      message: t.translate(
                                        'event_detail.filter_all',
                                        fallback: 'Todas',
                                      ),
                                      child: Semantics(
                                        label: t.translate(
                                          'event_detail.filter_all',
                                          fallback: 'Todas',
                                        ),
                                        child: Column(
                                          mainAxisSize: MainAxisSize.min,
                                          children: [
                                            const Icon(
                                                Icons.photo_library_outlined),
                                            const SizedBox(height: 2),
                                            Text(
                                              t.translate(
                                                  'event_detail.filter_all',
                                                  fallback: 'Todas'),
                                              style: const TextStyle(
                                                fontSize: 10,
                                                fontWeight: FontWeight.w800,
                                                height: 1.1,
                                              ),
                                              maxLines: 1,
                                              overflow: TextOverflow.ellipsis,
                                              textAlign: TextAlign.center,
                                            ),
                                          ],
                                        ),
                                      ),
                                    ),
                                  ),
                                ),
                                ButtonSegment(
                                  value: PhotosGalleryFilter.sharedByMe,
                                  label: KeyedSubtree(
                                    key: TutorialKeys.eventFilterShared,
                                    child: Tooltip(
                                      message: t.translate(
                                        'event_detail.filter_shared',
                                        fallback: 'Compartidas',
                                      ),
                                      child: Semantics(
                                        label: t.translate(
                                          'event_detail.filter_shared',
                                          fallback: 'Compartidas',
                                        ),
                                        child: Column(
                                          mainAxisSize: MainAxisSize.min,
                                          children: [
                                            const Icon(
                                                Icons.ios_share_outlined),
                                            const SizedBox(height: 2),
                                            Text(
                                              t.translate(
                                                  'event_detail.filter_shared',
                                                  fallback: 'Compartidas'),
                                              style: const TextStyle(
                                                fontSize: 10,
                                                fontWeight: FontWeight.w800,
                                                height: 1.1,
                                              ),
                                              maxLines: 1,
                                              overflow: TextOverflow.ellipsis,
                                              textAlign: TextAlign.center,
                                            ),
                                          ],
                                        ),
                                      ),
                                    ),
                                  ),
                                ),
                                ButtonSegment(
                                  value: PhotosGalleryFilter.mine,
                                  label: KeyedSubtree(
                                    key: TutorialKeys.eventFilterMine,
                                    child: Tooltip(
                                      message: t.translate(
                                        'event_detail.filter_mine',
                                        fallback: 'M├¡as',
                                      ),
                                      child: Semantics(
                                        label: t.translate(
                                          'event_detail.filter_mine',
                                          fallback: 'M├¡as',
                                        ),
                                        child: Column(
                                          mainAxisSize: MainAxisSize.min,
                                          children: [
                                            const Icon(Icons.person_outline),
                                            const SizedBox(height: 2),
                                            Text(
                                              t.translate(
                                                  'event_detail.filter_mine',
                                                  fallback: 'M├¡as'),
                                              style: const TextStyle(
                                                fontSize: 10,
                                                fontWeight: FontWeight.w800,
                                                height: 1.1,
                                              ),
                                              maxLines: 1,
                                              overflow: TextOverflow.ellipsis,
                                              textAlign: TextAlign.center,
                                            ),
                                          ],
                                        ),
                                      ),
                                    ),
                                  ),
                                ),
                              ],
                              selected: <PhotosGalleryFilter>{
                                controller.filter
                              },
                              showSelectedIcon: false,
                              onSelectionChanged: (value) async {
                                final next = value.isEmpty
                                    ? PhotosGalleryFilter.all
                                    : value.first;
                                controller.setFilter(next);
                                controller.setGuestIds(<String>{});
                                await controller.refresh(
                                    eventId: widget.eventId);
                              },
                            ),
                          ),
                          const SizedBox(width: 10),
                          FilledButton.tonal(
                            key: TutorialKeys.eventFilterGuests,
                            onPressed: controller.filter !=
                                    PhotosGalleryFilter.all
                                ? null
                                : () async {
                                    final guests = await _guestsFuture;
                                    if (!context.mounted) return;
                                    if (guests == null || guests.isEmpty)
                                      return;

                                    final initial = controller.guestIds;
                                    final selected =
                                        await showModalBottomSheet<Set<String>>(
                                      context: context,
                                      isScrollControlled: true,
                                      builder: (ctx) {
                                        final tmp = <String>{...initial};
                                        return StatefulBuilder(
                                          builder: (ctx, setModalState) {
                                            return SafeArea(
                                              child: Padding(
                                                padding:
                                                    const EdgeInsets.fromLTRB(
                                                        16, 12, 16, 12),
                                                child: Column(
                                                  mainAxisSize:
                                                      MainAxisSize.min,
                                                  children: [
                                                    Text(
                                                      t.translate(
                                                        'event_detail.guests_title',
                                                        fallback: 'Invitados',
                                                      ),
                                                      style: const TextStyle(
                                                        fontWeight:
                                                            FontWeight.w900,
                                                      ),
                                                    ),
                                                    const SizedBox(height: 8),
                                                    Flexible(
                                                      child: ListView.builder(
                                                        shrinkWrap: true,
                                                        itemCount:
                                                            guests.length,
                                                        itemBuilder: (ctx, i) {
                                                          final g = guests[i];
                                                          final title = (g.displayName !=
                                                                      null &&
                                                                  g.displayName!
                                                                      .trim()
                                                                      .isNotEmpty)
                                                              ? g.displayName!
                                                                  .trim()
                                                              : (g.email ??
                                                                  '-');

                                                          final gid =
                                                              g.userId ?? '';
                                                          final enabled =
                                                              gid.isNotEmpty;
                                                          final checked =
                                                              tmp.contains(gid);

                                                          return CheckboxListTile(
                                                            value: checked,
                                                            onChanged: !enabled
                                                                ? null
                                                                : (v) {
                                                                    setModalState(
                                                                        () {
                                                                      if (v ==
                                                                          true) {
                                                                        tmp.add(
                                                                            gid);
                                                                      } else {
                                                                        tmp.remove(
                                                                            gid);
                                                                      }
                                                                    });
                                                                  },
                                                            title: Text(title),
                                                            subtitle: g.email !=
                                                                    null
                                                                ? Text(g.email!)
                                                                : null,
                                                          );
                                                        },
                                                      ),
                                                    ),
                                                    const SizedBox(height: 8),
                                                    Row(
                                                      children: [
                                                        TextButton(
                                                          onPressed: () {
                                                            Navigator.of(ctx)
                                                                .pop(
                                                                    <String>{});
                                                          },
                                                          child: Text(
                                                            t.translate(
                                                              'event_detail.action_clear',
                                                              fallback: 'Clear',
                                                            ),
                                                          ),
                                                        ),
                                                        const Spacer(),
                                                        FilledButton(
                                                          onPressed: () {
                                                            Navigator.of(ctx)
                                                                .pop(tmp);
                                                          },
                                                          child: Text(
                                                            t.translate(
                                                              'event_detail.action_apply',
                                                              fallback: 'Apply',
                                                            ),
                                                          ),
                                                        )
                                                      ],
                                                    ),
                                                  ],
                                                ),
                                              ),
                                            );
                                          },
                                        );
                                      },
                                    );

                                    if (selected == null) return;
                                    controller.setGuestIds(selected);
                                    await controller.refresh(
                                        eventId: widget.eventId);
                                  },
                            style: FilledButton.styleFrom(
                              padding: const EdgeInsets.symmetric(
                                horizontal: 14,
                                vertical: 12,
                              ),
                              minimumSize: const Size(48, 44),
                            ),
                            child: Tooltip(
                              message: t.translate(
                                'event_detail.guests',
                                fallback: 'Invitados',
                              ),
                              child: Semantics(
                                label: t.translate(
                                  'event_detail.guests',
                                  fallback: 'Invitados',
                                ),
                                child: Column(
                                  mainAxisSize: MainAxisSize.min,
                                  children: [
                                    const Icon(Icons.groups_outlined),
                                    const SizedBox(height: 2),
                                    Text(
                                      t.translate('event_detail.guests',
                                          fallback: 'Invitados'),
                                      style: const TextStyle(
                                        fontSize: 10,
                                        fontWeight: FontWeight.w800,
                                        height: 1.1,
                                      ),
                                      maxLines: 1,
                                      overflow: TextOverflow.ellipsis,
                                      textAlign: TextAlign.center,
                                    ),
                                  ],
                                ),
                              ),
                            ),
                          ),
                        ],
                      ),
              ),
            ),
            Expanded(
              child: RefreshIndicator(
                onRefresh: () => controller.refresh(eventId: widget.eventId),
                child: Container(
                  color: OnesColors.surfaceWarm,
                  child: NotificationListener<ScrollNotification>(
                    onNotification: (notification) {
                      if (notification.metrics.axis != Axis.vertical) {
                        return false;
                      }
                      if (notification is ScrollUpdateNotification ||
                          notification is OverscrollNotification ||
                          notification is UserScrollNotification) {
                        _maybeLoadMore();
                      }
                      return false;
                    },
                    child: GridView.builder(
                      controller: _gridScrollController,
                      primary: false,
                      clipBehavior: Clip.hardEdge,
                      key: ValueKey('grid:${widget.eventId}'),
                      padding: EdgeInsets.zero,
                      gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
                        crossAxisCount:
                            _computePhotoGridCrossAxisCount(context),
                        mainAxisSpacing: 1,
                        crossAxisSpacing: 1,
                        childAspectRatio: eventPhotoGridAspectRatio(
                          MediaQuery.sizeOf(context).width,
                        ),
                      ),
                      itemCount: mergedIds.length,
                      itemBuilder: (context, index) {
                        final photoId = mergedIds[index];
                        if (index >= mergedIds.length - 6) {
                          WidgetsBinding.instance.addPostFrameCallback((_) {
                            if (!mounted) return;
                            final controller =
                                context.read<PhotosGalleryController>();
                            if (controller.loading || !controller.hasMore) {
                              return;
                            }
                            if (!_gridScrollController.hasClients) return;
                            final pos = _gridScrollController.position;
                            final threshold = (pos.viewportDimension * 2.0)
                                .clamp(1200.0, 3500.0)
                                .toDouble();
                            final nearBottom = pos.extentAfter < threshold;
                            if (!nearBottom) return;
                            controller.loadMore(eventId: widget.eventId);
                          });
                        }
                        final localPath = localPathById[photoId];
                        final remote = remoteById[photoId];
                        final remoteStatus =
                            (remote?.status ?? '').trim().toLowerCase();
                        final localStatus =
                            (localById[photoId]?.status as String? ?? '')
                                .trim()
                                .toLowerCase();
                        final processingFailed = remoteStatus == 'failed';
                        final processingRetryPending =
                            controller.isProcessingRetryPending(photoId);
                        final canRetryProcessing = processingFailed &&
                            remote?.processingRetryable == true &&
                            widget.currentUserId != null &&
                            remote?.guestId == widget.currentUserId;
                        final isRemoteReady =
                            remote != null && remoteStatus == 'ready';

                        final isLocalPending = localPath != null &&
                            localPath.isNotEmpty &&
                            !isRemoteReady;

                        final item =
                            !isLocalPending ? remoteById[photoId] : null;

                        final small = item?.smallUrl;
                        final medium = item?.mediumUrl;
                        final rawThumbUrl =
                            (small != null && small.isNotEmpty) ? small : null;
                        final rawViewerUrl =
                            (medium != null && medium.isNotEmpty)
                                ? medium
                                : null;

                        final thumbUrl = (rawThumbUrl != null &&
                                _urlBelongsToEvent(rawThumbUrl, widget.eventId))
                            ? rawThumbUrl
                            : null;
                        final viewerUrl = (rawViewerUrl != null &&
                                _urlBelongsToEvent(
                                    rawViewerUrl, widget.eventId))
                            ? rawViewerUrl
                            : null;

                        if (kDebugMode &&
                            rawThumbUrl != null &&
                            thumbUrl == null) {
                          debugPrint(
                            'gallery_url_guard: eventId=${widget.eventId} photoId=$photoId rejectedThumbUrl=$rawThumbUrl',
                          );
                        }
                        if (kDebugMode &&
                            rawViewerUrl != null &&
                            viewerUrl == null) {
                          debugPrint(
                            'gallery_url_guard: eventId=${widget.eventId} photoId=$photoId rejectedViewerUrl=$rawViewerUrl',
                          );
                        }

                        final canSelect = (!isLocalPending && item != null)
                            ? _canSelect(item.guestId)
                            : false;
                        final isSelected = _selectedIds.contains(photoId);

                        void toggleSelected() {
                          if (!canSelect) return;
                          setState(() {
                            final wasSelecting = _selecting;
                            _selecting = true;
                            if (isSelected) {
                              _selectedIds.remove(photoId);
                              if (_selectedIds.isEmpty) {
                                _selecting = false;
                              }
                            } else {
                              _selectedIds.add(photoId);
                            }
                            if (!wasSelecting && _selecting) {
                              WidgetsBinding.instance
                                  .addPostFrameCallback((_) async {
                                widget.onSelectionChanged?.call(true);
                                // Autodisparo tutorial de selección la primera vez
                                if (!_selectionTutorialShown) {
                                  _selectionTutorialShown = true;
                                  if (!mounted) return;
                                  final store = TutorialStore();
                                  final selectionSeenRoute =
                                      '${EventDetailPage.routeName}#selection';
                                  final show = await store.shouldShow(
                                    routeName: selectionSeenRoute,
                                  );
                                  if (show && mounted) {
                                    TutorialController.instance.start(
                                      context,
                                      routeName: EventDetailPage.routeName,
                                      seenRouteName: selectionSeenRoute,
                                      onlyStepIds: const [
                                        'event_sel_cancel',
                                        'event_sel_share',
                                        'event_sel_delete',
                                      ],
                                    );
                                  }
                                }
                              });
                            } else if (wasSelecting && !_selecting) {
                              WidgetsBinding.instance.addPostFrameCallback(
                                  (_) =>
                                      widget.onSelectionChanged?.call(false));
                            }
                          });
                        }

                        return InkWell(
                          key: ValueKey('${widget.eventId}:$photoId'),
                          onLongPress: canSelect ? toggleSelected : null,
                          onTap: () {
                            if (_selecting) {
                              toggleSelected();
                              return;
                            }

                            if (isLocalPending) {
                              return;
                            }
                            if (processingFailed) {
                              return;
                            }
                            if (viewerUrl == null || viewerUrl.isEmpty) {
                              ScaffoldMessenger.of(context).showSnackBar(
                                SnackBar(
                                  content: Text(
                                    t.translate(
                                      'event_detail.photo_processing',
                                      fallback:
                                          'La foto a├║n se est├í procesando.',
                                    ),
                                  ),
                                ),
                              );
                              return;
                            }

                            final remoteIndex = remoteItems
                                .indexWhere((it) => it.photoId == photoId);
                            if (remoteIndex < 0) {
                              return;
                            }

                            Navigator.of(context).push(
                              MaterialPageRoute(
                                builder: (_) => ChangeNotifierProvider<
                                    PhotosGalleryController>.value(
                                  value:
                                      context.read<PhotosGalleryController>(),
                                  child: PhotoViewerPage(
                                    eventId: widget.eventId,
                                    initialIndex: remoteIndex,
                                    currentUserId: widget.currentUserId,
                                  ),
                                ),
                              ),
                            );
                          },
                          borderRadius:
                              const BorderRadius.all(Radius.circular(12)),
                          child: Stack(
                            fit: StackFit.expand,
                            children: [
                              Ink(
                                color: Colors.black12,
                                child: isLocalPending
                                    ? Image.file(
                                        File(localPath),
                                        fit: BoxFit.cover,
                                        errorBuilder: (context, error, stack) {
                                          return const Center(
                                            child: Icon(
                                              Icons
                                                  .image_not_supported_outlined,
                                              color: Colors.white70,
                                              size: 32,
                                            ),
                                          );
                                        },
                                      )
                                    : (thumbUrl == null || thumbUrl.isEmpty)
                                        ? Center(
                                            child: Text(
                                              t.translate(
                                                remoteStatus == 'retrying'
                                                    ? 'event_detail.processing_retrying'
                                                    : 'event_detail.processing',
                                                fallback:
                                                    remoteStatus == 'retrying'
                                                        ? 'Reintentando...'
                                                        : 'Procesando',
                                              ),
                                              style: const TextStyle(
                                                color: Colors.white,
                                                fontSize: 11,
                                                fontWeight: FontWeight.w900,
                                              ),
                                            ),
                                          )
                                        : Image(
                                            key: ValueKey(
                                                'thumb:${widget.eventId}:$photoId'),
                                            image: CachedNetworkImageProvider(
                                              thumbUrl,
                                              cacheKey:
                                                  '${widget.eventId}:$photoId:s',
                                            ),
                                            fit: BoxFit.cover,
                                            gaplessPlayback: false,
                                            frameBuilder:
                                                (context, child, frame, _) {
                                              if (frame != null) return child;
                                              return const SizedBox.expand(
                                                child: ColoredBox(
                                                  color: Colors.black12,
                                                ),
                                              );
                                            },
                                            errorBuilder:
                                                (context, error, stackTrace) {
                                              return const SizedBox.expand();
                                            },
                                          ),
                              ),
                              Positioned(
                                left: 6,
                                top: 6,
                                child: OfficialPhotoStar(
                                  ownerName: item?.ownerName,
                                  photoOrigin: item?.photoOrigin,
                                ),
                              ),
                              if (isLocalPending)
                                Positioned(
                                  right: 8,
                                  bottom: 8,
                                  child: PhotoUploadStatusBadge(
                                    status: localStatus.isNotEmpty
                                        ? localStatus
                                        : remoteStatus,
                                    progress: uploader
                                        .uploadProgressByPhotoId(photoId),
                                    onRetry: localStatus == 'failed'
                                        ? () => uploader.retryFailedByPhotoId(
                                              eventId: widget.eventId,
                                              photoId: photoId,
                                            )
                                        : null,
                                  ),
                                ),
                              if (processingFailed && remote != null)
                                PhotoProcessingFailureOverlay(
                                  message: t.translate(
                                    canRetryProcessing
                                        ? 'event_detail.processing_failed'
                                        : 'event_detail.processing_upload_again',
                                    fallback: canRetryProcessing
                                        ? 'No se pudieron generar las miniaturas'
                                        : 'Vuelve a subir la foto',
                                  ),
                                  canRetry: canRetryProcessing,
                                  retryPending: processingRetryPending ||
                                      controller.loading,
                                  retryLabel: t.translate(
                                    'event_detail.processing_retry',
                                    fallback: 'Reintentar',
                                  ),
                                  retryingLabel: t.translate(
                                    'event_detail.processing_retry_queued',
                                    fallback: 'En cola',
                                  ),
                                  onRetry: () => _retryPhotoProcessing(
                                    controller,
                                    remote,
                                    t,
                                  ),
                                ),
                              if (_selecting)
                                Positioned(
                                  left: item?.ownerName?.trim() ==
                                          'Fotografía oficial'
                                      ? 32
                                      : 6,
                                  top: 6,
                                  child: Container(
                                    width: 22,
                                    height: 22,
                                    decoration: BoxDecoration(
                                      color: isSelected
                                          ? OnesColors.purpleMid
                                          : Colors.black.withOpacity(0.35),
                                      borderRadius: BorderRadius.circular(99),
                                      border: Border.all(
                                        color: Colors.white.withOpacity(0.85),
                                        width: 2,
                                      ),
                                    ),
                                    child: isSelected
                                        ? const Icon(
                                            Icons.check,
                                            size: 16,
                                            color: OnesColors.white,
                                          )
                                        : const SizedBox.shrink(),
                                  ),
                                ),
                              if (item?.shared == true &&
                                  !(widget.currentUserId == null ||
                                      item?.sharedByUserId == null ||
                                      item?.sharedByUserId !=
                                          widget.currentUserId))
                                Positioned(
                                  left: 0,
                                  right: 0,
                                  bottom: 0,
                                  child: Container(
                                    padding: const EdgeInsets.symmetric(
                                      horizontal: 6,
                                      vertical: 4,
                                    ),
                                    color: OnesColors.yellow.withOpacity(0.72),
                                    child: Text(
                                      t.translate(
                                        'event_detail.shared',
                                        fallback: 'Shared',
                                      ),
                                      style: const TextStyle(
                                        color: OnesColors.black,
                                        fontSize: 11,
                                        fontWeight: FontWeight.w900,
                                      ),
                                      maxLines: 1,
                                      overflow: TextOverflow.ellipsis,
                                      textAlign: TextAlign.center,
                                    ),
                                  ),
                                ),
                              if (item?.shared == true &&
                                  (widget.currentUserId == null ||
                                      item?.sharedByUserId == null ||
                                      item?.sharedByUserId !=
                                          widget.currentUserId))
                                Positioned(
                                  left: 0,
                                  right: 0,
                                  bottom: 0,
                                  child: Container(
                                    padding: const EdgeInsets.symmetric(
                                      horizontal: 6,
                                      vertical: 4,
                                    ),
                                    color: _badgeColorForIdentity(
                                      (item!.guestId.isNotEmpty)
                                          ? item.guestId
                                          : ((item.ownerName ?? 'Invitado')
                                              .trim()),
                                    ).withOpacity(0.62),
                                    child: Text(
                                      (item.ownerName != null &&
                                              item.ownerName!.isNotEmpty)
                                          ? '${item.ownerName}'
                                          : t.translate(
                                              'event_detail.guest',
                                              fallback: 'Invitado',
                                            ),
                                      style: TextStyle(
                                        color: _badgeTextColor(
                                          _badgeColorForIdentity(
                                            (item.guestId.isNotEmpty)
                                                ? item.guestId
                                                : ((item.ownerName ??
                                                        'Invitado')
                                                    .trim()),
                                          ),
                                        ),
                                        fontSize: 11,
                                        fontWeight: FontWeight.w900,
                                      ),
                                      maxLines: 1,
                                      overflow: TextOverflow.ellipsis,
                                      textAlign: TextAlign.center,
                                    ),
                                  ),
                                ),
                              if (_selecting && !canSelect)
                                Container(
                                  color: Colors.black.withOpacity(0.15),
                                ),
                            ],
                          ),
                        );
                      },
                    ),
                  ),
                ),
              ),
            ),
          ],
        ),
        if (_selecting)
          Positioned(
            left: 0,
            right: 0,
            bottom: 0,
            child: Container(
              padding: const EdgeInsets.fromLTRB(12, 10, 12, 10),
              color: OnesColors.white,
              child: Builder(
                builder: (context) {
                  final selected = controller.items
                      .where((it) => _selectedIds.contains(it.photoId))
                      .toList(growable: false);
                  final anyShared = selected.any((it) => it.shared);
                  final anyNotShared = selected.any((it) => !it.shared);
                  final me = widget.currentUserId;
                  final allOwnUnshared = _selectedIds.isNotEmpty &&
                      !anyShared &&
                      me != null &&
                      selected.every((it) => it.guestId == me);

                  return Row(
                    children: [
                      Expanded(
                        child: Tooltip(
                          message: t.translate(
                            'event_detail.action_cancel',
                            fallback: 'Cancelar',
                          ),
                          child: OutlinedButton(
                            key: TutorialKeys.eventSelCancel,
                            onPressed:
                                controller.loading ? null : _exitSelectionMode,
                            child: Column(
                              mainAxisSize: MainAxisSize.min,
                              children: [
                                const Icon(Icons.close),
                                const SizedBox(height: 2),
                                Text(
                                  t.translate('event_detail.action_cancel',
                                      fallback: 'Cancelar'),
                                  style: const TextStyle(
                                    fontSize: 10,
                                    fontWeight: FontWeight.w800,
                                    height: 1.1,
                                  ),
                                  maxLines: 1,
                                  overflow: TextOverflow.ellipsis,
                                  textAlign: TextAlign.center,
                                ),
                              ],
                            ),
                          ),
                        ),
                      ),
                      const SizedBox(width: 8),
                      Expanded(
                        child: Tooltip(
                          message: anyShared && !anyNotShared
                              ? t.translate(
                                  'event_detail.action_unshare',
                                  fallback: 'Descompartir',
                                )
                              : t.translate(
                                  'event_detail.action_share',
                                  fallback: 'Compartir',
                                ),
                          child: FilledButton(
                            key: TutorialKeys.eventSelShare,
                            style: FilledButton.styleFrom(
                              backgroundColor: OnesColors.purpleMid,
                              foregroundColor: OnesColors.white,
                            ),
                            onPressed: (controller.loading ||
                                    _selectedIds.isEmpty)
                                ? null
                                : () async {
                                    final messenger =
                                        ScaffoldMessenger.of(context);
                                    final ids =
                                        _selectedIds.toList(growable: false);

                                    if (anyShared && anyNotShared) {
                                      messenger.showSnackBar(
                                        SnackBar(
                                          content: Text(
                                            t.translate(
                                              'event_detail.error_mix_shared_private',
                                              fallback:
                                                  'No puedes mezclar fotos compartidas y privadas.',
                                            ),
                                          ),
                                        ),
                                      );
                                      return;
                                    }

                                    try {
                                      if (anyShared) {
                                        await context
                                            .read<PhotosGalleryController>()
                                            .unsharePhotos(
                                              eventId: widget.eventId,
                                              photoIds: ids,
                                            );
                                        if (!mounted) return;
                                        messenger.showSnackBar(
                                          SnackBar(
                                            content: Text(
                                              t.translate(
                                                'event_detail.photos_unshared',
                                                fallback:
                                                    'Fotos descompartidas.',
                                              ),
                                            ),
                                          ),
                                        );
                                      } else {
                                        await context
                                            .read<PhotosGalleryController>()
                                            .sharePhotos(
                                              eventId: widget.eventId,
                                              photoIds: ids,
                                            );
                                        if (!mounted) return;
                                        messenger.showSnackBar(
                                          SnackBar(
                                            content: Text(
                                              t.translate(
                                                'event_detail.photos_shared',
                                                fallback: 'Fotos compartidas.',
                                              ),
                                            ),
                                          ),
                                        );
                                      }
                                      _exitSelectionMode();
                                    } catch (e) {
                                      if (!mounted) return;
                                      messenger.showSnackBar(
                                        SnackBar(
                                          content: Text(
                                            '${t.translate('event_detail.error_update_failed', fallback: 'No se pudo actualizar')}: $e',
                                          ),
                                        ),
                                      );
                                    }
                                  },
                            child: Column(
                              mainAxisSize: MainAxisSize.min,
                              children: [
                                anyShared && !anyNotShared
                                    ? const Icon(Icons.remove_circle_outline)
                                    : const Icon(Icons.ios_share_outlined),
                                const SizedBox(height: 2),
                                Text(
                                  anyShared && !anyNotShared
                                      ? t.translate(
                                          'event_detail.action_unshare',
                                          fallback: 'Quitar')
                                      : t.translate('event_detail.action_share',
                                          fallback: 'Compartir'),
                                  style: const TextStyle(
                                    color: OnesColors.white,
                                    fontSize: 10,
                                    fontWeight: FontWeight.w800,
                                    height: 1.1,
                                  ),
                                  maxLines: 1,
                                  overflow: TextOverflow.ellipsis,
                                  textAlign: TextAlign.center,
                                ),
                              ],
                            ),
                          ),
                        ),
                      ),
                      const SizedBox(width: 8),
                      Expanded(
                        child: Tooltip(
                          message: t.translate(
                              'event_detail.action_use_as_cover',
                              fallback: 'Usar como cover'),
                          child: FilledButton.tonal(
                            onPressed:
                                (controller.loading || _selectedIds.length != 1)
                                    ? null
                                    : () async {
                                        final messenger =
                                            ScaffoldMessenger.of(context);
                                        final pid = _selectedIds.first;
                                        try {
                                          final covers = context
                                              .read<EventCoversApiRepository>();
                                          final authc =
                                              context.read<AuthController>();
                                          covers.setIdToken(authc.idToken);
                                          await covers.setFromPhoto(
                                              eventId: widget.eventId,
                                              photoId: pid);
                                          if (!mounted) return;
                                          context
                                              .read<EventCoverUrlsController>()
                                              .invalidate(widget.eventId);
                                          await context
                                              .read<EventsController>()
                                              .select(widget.eventId);
                                          if (!mounted) return;
                                          _exitSelectionMode();
                                          messenger.showSnackBar(
                                            SnackBar(
                                                content: Text(t.translate(
                                                    'event_detail.cover_updated',
                                                    fallback:
                                                        'Cover actualizado'))),
                                          );
                                        } catch (e) {
                                          if (!mounted) return;
                                          messenger.showSnackBar(
                                            SnackBar(
                                                content: Text(
                                                    '${t.translate('common.error', fallback: 'Error')}: $e')),
                                          );
                                        }
                                      },
                            child: Column(
                              mainAxisSize: MainAxisSize.min,
                              children: [
                                const Icon(Icons.wallpaper_outlined),
                                const SizedBox(height: 2),
                                Text(
                                  t.translate(
                                      'event_detail.action_use_as_cover',
                                      fallback: 'Usar como cover'),
                                  style: const TextStyle(
                                    fontSize: 10,
                                    fontWeight: FontWeight.w800,
                                    height: 1.1,
                                  ),
                                  maxLines: 1,
                                  overflow: TextOverflow.ellipsis,
                                  textAlign: TextAlign.center,
                                ),
                              ],
                            ),
                          ),
                        ),
                      ),
                      const SizedBox(width: 8),
                      Expanded(
                        child: Tooltip(
                          message: t.translate(
                            'event_detail.action_delete',
                            fallback: 'Eliminar',
                          ),
                          child: FilledButton(
                            key: TutorialKeys.eventSelDelete,
                            style: FilledButton.styleFrom(
                              backgroundColor: Colors.red.shade700,
                              foregroundColor: OnesColors.white,
                            ),
                            onPressed: (controller.loading || !allOwnUnshared)
                                ? null
                                : () async {
                                    final messenger =
                                        ScaffoldMessenger.of(context);
                                    final ids =
                                        _selectedIds.toList(growable: false);
                                    final confirmed = await showDialog<bool>(
                                      context: context,
                                      builder: (ctx) => AlertDialog(
                                        title: Text(
                                          t.translate(
                                            'event_detail.delete_confirm_title',
                                            fallback: 'Eliminar fotos',
                                          ),
                                        ),
                                        content: Text(
                                          t.translate(
                                            'event_detail.delete_confirm_body',
                                            fallback:
                                                '┬┐Eliminar ${ids.length} foto(s)? Esta acci├│n no se puede deshacer.',
                                          ),
                                        ),
                                        actions: [
                                          TextButton(
                                            onPressed: () =>
                                                Navigator.of(ctx).pop(false),
                                            child: Text(
                                              t.translate(
                                                'event_detail.action_cancel',
                                                fallback: 'Cancelar',
                                              ),
                                            ),
                                          ),
                                          FilledButton(
                                            style: FilledButton.styleFrom(
                                              backgroundColor:
                                                  Colors.red.shade700,
                                            ),
                                            onPressed: () =>
                                                Navigator.of(ctx).pop(true),
                                            child: Text(
                                              t.translate(
                                                'event_detail.action_delete',
                                                fallback: 'Eliminar',
                                              ),
                                            ),
                                          ),
                                        ],
                                      ),
                                    );
                                    if (confirmed != true) return;
                                    try {
                                      await context
                                          .read<PhotosGalleryController>()
                                          .deletePhotos(
                                            eventId: widget.eventId,
                                            photoIds: ids,
                                          );
                                      if (!mounted) return;
                                      _exitSelectionMode();
                                      messenger.showSnackBar(
                                        SnackBar(
                                          content: Text(
                                            t.translate(
                                              'event_detail.photos_deleted',
                                              fallback: 'Fotos eliminadas.',
                                            ),
                                          ),
                                        ),
                                      );
                                    } catch (e) {
                                      if (!mounted) return;
                                      messenger.showSnackBar(
                                        SnackBar(
                                          content: Text(
                                            '${t.translate('event_detail.error_update_failed', fallback: 'No se pudo eliminar')}: $e',
                                          ),
                                        ),
                                      );
                                    }
                                  },
                            child: Column(
                              mainAxisSize: MainAxisSize.min,
                              children: [
                                const Icon(Icons.delete_outline),
                                const SizedBox(height: 2),
                                Text(
                                  t.translate('event_detail.action_delete',
                                      fallback: 'Eliminar'),
                                  style: const TextStyle(
                                    color: OnesColors.white,
                                    fontSize: 10,
                                    fontWeight: FontWeight.w800,
                                    height: 1.1,
                                  ),
                                  maxLines: 1,
                                  overflow: TextOverflow.ellipsis,
                                  textAlign: TextAlign.center,
                                ),
                              ],
                            ),
                          ),
                        ),
                      ),
                    ],
                  );
                },
              ),
            ),
          ),
      ],
    );
  }
}

class _DetailsTab extends StatefulWidget {
  final String eventId;
  final Future<void> Function(bool tournamentEnabledHint) reloadComplements;
  final String? coverKey;
  final String title;
  final String eventType;
  final DateTime startAt;
  final DateTime endAt;
  final String location;
  final List<String> frameIds;
  final bool isOwner;
  final bool allowGuestInvites;
  final bool isMaster;
  final bool inviteLinkEnabled;
  final String? eventCode;
  final Future<void> Function()? onProfessionalsChanged;

  const _DetailsTab({
    required this.eventId,
    required this.reloadComplements,
    required this.coverKey,
    required this.title,
    required this.eventType,
    required this.startAt,
    required this.endAt,
    required this.location,
    required this.frameIds,
    required this.isOwner,
    required this.allowGuestInvites,
    this.isMaster = false,
    required this.inviteLinkEnabled,
    this.eventCode,
    this.onProfessionalsChanged,
  });

  @override
  State<_DetailsTab> createState() => _DetailsTabState();
}

class _DetailsTabState extends State<_DetailsTab> {
  final _emailController = TextEditingController();

  Future<List<EventGuest>>? _guestsFuture;
  Future<Map<String, String>>? _frameNamesFuture;
  Future<EventInviteLink>? _inviteLinkFuture;
  Future<EventQrInfo>? _qrFuture;
  bool _updatingInviteLink = false;
  bool _sharingQr = false;

  String? _inviteError;

  @override
  void initState() {
    super.initState();
    _refreshGuests();
    _refreshFrameNames();
    _refreshInviteLink();
    _refreshQr();
  }

  @override
  void didUpdateWidget(covariant _DetailsTab oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.eventId != oldWidget.eventId ||
        widget.title != oldWidget.title ||
        widget.eventCode != oldWidget.eventCode ||
        widget.isOwner != oldWidget.isOwner ||
        widget.isMaster != oldWidget.isMaster ||
        widget.allowGuestInvites != oldWidget.allowGuestInvites) {
      _refreshInviteLink();
      _refreshQr();
    }
  }

  Future<XFile> _downloadQrToXFile(String? url, {String? fallbackCode}) async {
    Uint8List bytes;
    if (url == null || url.isEmpty) {
      if (fallbackCode == null || fallbackCode.isEmpty) {
        throw StateError('Event QR is unavailable');
      }
      final data = await QrPainter(
        data: fallbackCode,
        version: QrVersions.auto,
        errorCorrectionLevel: QrErrorCorrectLevel.Q,
      ).toImageData(1024, format: ui.ImageByteFormat.png);
      if (data == null) throw StateError('Could not render event QR');
      bytes = data.buffer.asUint8List();
    } else {
      final response = await Dio().get<List<int>>(
        url,
        options: Options(responseType: ResponseType.bytes),
      );
      bytes = Uint8List.fromList(response.data ?? const <int>[]);
    }
    if (bytes.length < 8 ||
        bytes[0] != 0x89 ||
        bytes[1] != 0x50 ||
        bytes[2] != 0x4E ||
        bytes[3] != 0x47 ||
        bytes[4] != 0x0D ||
        bytes[5] != 0x0A ||
        bytes[6] != 0x1A ||
        bytes[7] != 0x0A) {
      throw StateError('QR download is not a PNG image');
    }

    return XFile.fromData(
      bytes,
      mimeType: 'image/png',
      name: 'ones-event-qr.png',
    );
  }

  void _refreshInviteLink() {
    if (widget.isMaster || !(widget.isOwner || widget.allowGuestInvites)) {
      _inviteLinkFuture = null;
      return;
    }
    _inviteLinkFuture =
        context.read<EventsRepository>().getInviteLink(widget.eventId);
  }

  void _refreshQr() {
    if (widget.isMaster || !(widget.isOwner || widget.allowGuestInvites)) {
      _qrFuture = null;
      return;
    }
    _qrFuture = _loadQr();
  }

  Future<EventQrInfo> _loadQr() {
    final repo = context.read<EventsRepository>();
    return (widget.isOwner
            ? repo.ensureEventQr(widget.eventId)
            : repo.getEventQr(widget.eventId))
        .catchError((Object error) {
      final code = widget.eventCode?.trim();
      if (code != null && code.isNotEmpty) {
        return const EventQrInfo(
          urlLarge: '',
          urlSmall: null,
          urlLatest: '',
          hash: null,
        );
      }
      throw error;
    });
  }

  void _refreshFrameNames() {
    final ids = widget.frameIds;
    if (ids.isEmpty) {
      setState(() {
        _frameNamesFuture = Future.value(const <String, String>{});
      });
      return;
    }

    setState(() {
      _frameNamesFuture = _loadFrameNames(ids);
    });
  }

  Future<Map<String, String>> _loadFrameNames(List<String> frameIds) async {
    final wanted = frameIds.toSet();
    final resolved = <String, String>{};

    final repo = context.read<FramesApiRepository>();
    String? nextToken;

    for (int guard = 0; guard < 50; guard++) {
      final res = await repo.listFrames(limit: 50, nextToken: nextToken);
      for (final it in res.items) {
        if (!wanted.contains(it.frameId)) continue;
        final name = (it.name != null && it.name!.trim().isNotEmpty)
            ? it.name!.trim()
            : it.frameId;
        resolved[it.frameId] = name;
      }

      if (resolved.length >= wanted.length) break;
      nextToken = res.nextToken;
      if (nextToken == null || nextToken.isEmpty) break;
    }

    return resolved;
  }

  void _refreshGuests() {
    setState(() {
      _guestsFuture =
          context.read<EventsRepository>().listEventGuestsV2(widget.eventId);
    });
  }

  @override
  void dispose() {
    _emailController.dispose();
    super.dispose();
  }

  Future<void> _addInvitee() async {
    final t = context.read<TranslationsService>();
    final email = _emailController.text.trim();

    final normalizedEmail = email.toLowerCase();

    if (email.isEmpty) {
      setState(() {
        _inviteError = t.translate(
          'event_detail.error_enter_email',
          fallback: 'Please enter an email.',
        );
      });
      return;
    }

    if (!looksLikeEmail(normalizedEmail)) {
      setState(() {
        _inviteError = t.translate(
          'event_detail.error_invalid_email',
          fallback: 'Please enter a valid email.',
        );
      });
      return;
    }

    final repo = context.read<EventsRepository>();
    try {
      setState(() {
        _inviteError = null;
      });
      await repo.inviteEventGuests(widget.eventId, [normalizedEmail]);
      if (!mounted) return;
      _emailController.clear();
      FocusScope.of(context).unfocus();
      _refreshGuests();
    } catch (_) {
      if (!mounted) return;
      setState(() {
        _inviteError = t.translate(
          'event_detail.error_invite_failed',
          fallback: 'Failed to invite guest.',
        );
      });
    }

    if (!mounted) return;
    setState(() {
      _inviteError = null;
      _emailController.clear();
      FocusScope.of(context).unfocus();
    });
  }

  @override
  Widget build(BuildContext context) {
    final coverUrls = context.watch<EventCoverUrlsController>();
    final events = context.watch<EventsController>();
    final t = context.watch<TranslationsService>();

    Widget buildFallbackCover() {
      return ColoredBox(
        color: OnesColors.white,
        child: Center(
          child: Image.asset(
            _defaultEventCoverAsset,
            width: 84,
            height: 84,
            fit: BoxFit.contain,
          ),
        ),
      );
    }

    final start = widget.startAt.toLocal();
    final end = widget.endAt.toLocal();
    final canInvite =
        !widget.isMaster && (widget.isOwner || widget.allowGuestInvites);
    final location = widget.location.trim().isEmpty ? '-' : widget.location;
    final description =
        widget.eventType.trim().isEmpty ? '-' : widget.eventType;

    return ListView(
      children: [
        FutureBuilder<String?>(
          future: coverUrls.getUrlIfAny(
            eventId: widget.eventId,
            coverKey: widget.coverKey,
          ),
          builder: (context, snapshot) {
            final url = snapshot.data;

            return ClipRRect(
              borderRadius: const BorderRadius.all(Radius.circular(12)),
              child: SizedBox(
                height: 160,
                width: double.infinity,
                child: (url != null && url.isNotEmpty)
                    ? Image.network(
                        url,
                        fit: BoxFit.cover,
                        errorBuilder: (_, __, ___) => buildFallbackCover(),
                      )
                    : buildFallbackCover(),
              ),
            );
          },
        ),
        const SizedBox(height: 8),
        FutureBuilder<List<EventGuest>>(
          future: _guestsFuture,
          builder: (context, snapGuests) {
            final auth = context.read<AuthController>();
            bool accepted = false;
            final meId = auth.user?.userId.trim();
            final meEmail = auth.user?.email?.trim().toLowerCase();
            final rows = snapGuests.data;
            if (!widget.isOwner && rows != null && rows.isNotEmpty) {
              for (final g in rows) {
                final status = g.status.trim().toLowerCase();
                if (status != 'accepted') continue;
                final uid = g.userId?.trim();
                final mail = g.email?.trim().toLowerCase();
                if (uid != null &&
                    uid.isNotEmpty &&
                    meId != null &&
                    meId.isNotEmpty &&
                    uid == meId) {
                  accepted = true;
                  break;
                }
                if (mail != null &&
                    mail.isNotEmpty &&
                    meEmail != null &&
                    meEmail.isNotEmpty &&
                    mail == meEmail) {
                  accepted = true;
                  break;
                }
              }
            }
            final canChangeCover =
                !widget.isMaster && (widget.isOwner || accepted);
            if (!canChangeCover) return const SizedBox.shrink();

            Future<void> onChangeCover() async {
              await showModalBottomSheet<void>(
                context: context,
                isScrollControlled: true,
                builder: (_) {
                  return SafeArea(
                    child: Padding(
                      padding: const EdgeInsets.fromLTRB(16, 12, 16, 16),
                      child: Column(
                        mainAxisSize: MainAxisSize.min,
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            t.translate('event_detail.action_change_cover',
                                fallback: 'Cambiar cover'),
                            style: const TextStyle(
                                fontWeight: FontWeight.w900, fontSize: 16),
                          ),
                          const SizedBox(height: 12),
                          FilledButton.icon(
                            onPressed: () async {
                              Navigator.of(context).pop();
                              final res = await FilePicker.platform.pickFiles(
                                type: FileType.custom,
                                allowMultiple: false,
                                withData: true,
                                allowedExtensions: const ['jpg', 'jpeg', 'png'],
                              );
                              if (res == null || res.files.isEmpty) return;
                              final f = res.files.first;
                              String name = f.name;
                              String ext = '';
                              final idx = name.lastIndexOf('.');
                              if (idx >= 0)
                                ext = name.substring(idx + 1).toLowerCase();
                              String contentType =
                                  (ext == 'png') ? 'image/png' : 'image/jpeg';
                              Uint8List? bytes = f.bytes;
                              if (bytes == null && (f.path ?? '').isNotEmpty) {
                                try {
                                  final file = File(f.path!);
                                  bytes = await file.readAsBytes();
                                } catch (_) {}
                              }
                              if (bytes == null || bytes.isEmpty) return;

                              final covers =
                                  context.read<EventCoversApiRepository>();
                              final authc = context.read<AuthController>();
                              covers.setIdToken(authc.idToken);

                              try {
                                final p = await covers.presignUpload(
                                  eventId: widget.eventId,
                                  contentType: contentType,
                                );

                                final photosApi =
                                    context.read<EventPhotosApi>();
                                await photosApi.uploadBytesToPresignedUrl(
                                  putUrl: p.uploadUrl,
                                  bytes: bytes,
                                  contentType: contentType,
                                );

                                await covers.setFromUpload(
                                  eventId: widget.eventId,
                                  uploadKey: p.uploadKey,
                                );

                                if (!mounted) return;
                                coverUrls.invalidate(widget.eventId);
                                await context
                                    .read<EventsController>()
                                    .select(widget.eventId);
                                if (!mounted) return;
                                ScaffoldMessenger.of(context).showSnackBar(
                                  SnackBar(
                                      content: Text(t.translate(
                                          'event_detail.cover_updated',
                                          fallback: 'Cover actualizado'))),
                                );
                              } catch (e) {
                                if (!mounted) return;
                                ScaffoldMessenger.of(context).showSnackBar(
                                  SnackBar(
                                      content: Text(
                                          '${t.translate('common.error', fallback: 'Error')}: $e')),
                                );
                              }
                            },
                            icon: const Icon(Icons.upload_file),
                            label: Text(t.translate(
                                'event_detail.action_upload_image',
                                fallback: 'Subir imagen')),
                          ),
                          const SizedBox(height: 10),
                          OutlinedButton.icon(
                            onPressed: null,
                            icon: const Icon(Icons.image_outlined),
                            label: Text(t.translate(
                                'event_detail.action_use_event_photo',
                                fallback: 'Usar foto del evento (pronto)')),
                          ),
                        ],
                      ),
                    ),
                  );
                },
              );
            }

            return Padding(
              padding: const EdgeInsets.symmetric(horizontal: 16),
              child: Align(
                alignment: Alignment.centerLeft,
                child: OutlinedButton.icon(
                  onPressed: onChangeCover,
                  icon: const Icon(Icons.wallpaper_outlined),
                  label: Text(t.translate('event_detail.action_change_cover',
                      fallback: 'Cambiar cover')),
                ),
              ),
            );
          },
        ),
        const SizedBox(height: 14),
        EventDetailSectionCard(
          title: t.translate(
            'event_detail.section_event_details',
            fallback: 'Event Details',
          ),
          trailing: widget.isOwner && !widget.isMaster
              ? IconButton(
                  tooltip: t.translate(
                    'event_detail.action_edit_tooltip',
                    fallback: 'Editar',
                  ),
                  onPressed: () async {
                    final current = events.selected;
                    if (current == null) return;

                    final result =
                        await Navigator.of(context).push<EditEventResult>(
                      MaterialPageRoute(
                        builder: (_) => EditEventPage(initial: current),
                      ),
                    );
                    if (!context.mounted) return;
                    if (result?.saved == true) {
                      await context
                          .read<EventsController>()
                          .select(widget.eventId);
                      if (!context.mounted) return;
                      await widget.reloadComplements(
                        result?.tournamentEnabled ?? false,
                      );
                      if (!context.mounted) return;
                      _refreshFrameNames();
                    }
                  },
                  icon: const Icon(
                    Icons.edit,
                    color: OnesColors.purpleDeep,
                  ),
                )
              : null,
          children: [
            Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Expanded(
                  child: ReadOnlyField(
                    label: t.translate(
                      'event_detail.field_event_name',
                      fallback: 'Event Name',
                    ),
                    value: widget.title,
                  ),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: ReadOnlyField(
                    label: t.translate(
                      'event_detail.field_location',
                      fallback: 'Location',
                    ),
                    value: location,
                  ),
                ),
              ],
            ),
            const SizedBox(height: 12),
            Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Expanded(
                  child: ReadOnlyField(
                    label: t.translate(
                      'event_detail.field_starts',
                      fallback: 'Starts',
                    ),
                    value:
                        '${formatMonthDayYear(start)} • ${formatTimeOfDay(start)}',
                  ),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: ReadOnlyField(
                    label: t.translate(
                      'event_detail.field_ends',
                      fallback: 'Ends',
                    ),
                    value:
                        '${formatMonthDayYear(end)} • ${formatTimeOfDay(end)}',
                  ),
                ),
              ],
            ),
            const SizedBox(height: 12),
            ReadOnlyField(
              label: t.translate(
                'event_detail.field_description',
                fallback: 'Description',
              ),
              value: description,
              maxLines: null,
              overflow: null,
            ),
            const SizedBox(height: 12),
            if (!widget.isMaster)
              EventCodeDisplay(
                label: t.translate(
                  'event_detail.event_code',
                  fallback: 'Código de evento',
                ),
                code: widget.eventCode ?? '',
                unavailableText: t.translate(
                  'event_detail.event_code_unavailable',
                  fallback: 'No disponible',
                ),
              ),
          ],
        ),
        const SizedBox(height: 14),
        if (!widget.isMaster)
          EventDetailSectionCard(
            title: 'Fotógrafos y organizadores',
            children: [
              const Text(
                'Asocia perfiles profesionales para que los asistentes puedan consultar su vitrina.',
              ),
              if (widget.isOwner) ...[
                const SizedBox(height: 10),
                SizedBox(
                  width: double.infinity,
                  child: OutlinedButton.icon(
                    onPressed: () async {
                      final changed = await Navigator.of(context)
                          .push<bool>(MaterialPageRoute(
                        builder: (_) => EventProfessionalsManagerPage(
                          eventId: widget.eventId,
                        ),
                      ));
                      if (changed == true) {
                        await widget.onProfessionalsChanged?.call();
                      }
                    },
                    icon: const Icon(Icons.business_center_outlined),
                    label: const Text('Administrar perfiles del evento'),
                  ),
                ),
              ],
            ],
          ),
        if (!widget.isMaster) const SizedBox(height: 14),
        EventDetailSectionCard(
          title: t.translate(
            'event_detail.section_frames',
            fallback: 'Frames',
          ),
          children: [
            FutureBuilder<Map<String, String>>(
              future: _frameNamesFuture,
              builder: (context, snapshot) {
                if (widget.frameIds.isEmpty) {
                  return ReadOnlyField(
                    label: t.translate(
                      'event_detail.selected_frames',
                      fallback: 'Selected frames',
                    ),
                    value: '-',
                  );
                }

                final resolved = snapshot.data ?? const <String, String>{};
                final lines = widget.frameIds
                    .map((id) => resolved[id] ?? id)
                    .toList(growable: false);

                return Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      t.translate(
                        'event_detail.selected_frames',
                        fallback: 'Selected frames',
                      ),
                      style: TextStyle(
                        color: OnesColors.black.withOpacity(0.55),
                        fontWeight: FontWeight.w700,
                        fontSize: 12,
                      ),
                    ),
                    const SizedBox(height: 6),
                    ...lines.map(
                      (name) => Padding(
                        padding: const EdgeInsets.only(bottom: 6),
                        child: Row(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              'ÔÇó ',
                              style: TextStyle(
                                fontWeight: FontWeight.w900,
                                color: OnesColors.black.withOpacity(0.75),
                              ),
                            ),
                            Expanded(
                              child: Text(
                                name,
                                style: const TextStyle(
                                  fontWeight: FontWeight.w900,
                                  fontSize: 14,
                                  color: OnesColors.black,
                                ),
                              ),
                            ),
                          ],
                        ),
                      ),
                    ),
                  ],
                );
              },
            ),
          ],
        ),
        const SizedBox(height: 14),
        EventDetailSectionCard(
          children: [
            if (canInvite) ...[
              FutureBuilder<EventInviteLink>(
                future: _inviteLinkFuture,
                builder: (context, snapshot) {
                  if (snapshot.connectionState == ConnectionState.waiting) {
                    return const Padding(
                      padding: EdgeInsets.only(bottom: 12),
                      child: LinearProgressIndicator(),
                    );
                  }

                  final link = snapshot.data;
                  if (snapshot.hasError || link == null || link.url.isEmpty) {
                    return const SizedBox(height: 0);
                  }

                  final canUseLink = link.enabled || widget.isOwner;

                  Future<void> onCopy() async {
                    await Clipboard.setData(ClipboardData(text: link.url));
                    if (!context.mounted) return;
                    ScaffoldMessenger.of(context).showSnackBar(
                      SnackBar(
                        content: Text(
                          t.translate(
                            'event_detail.invite_link_copied',
                            fallback: 'Invite link copied.',
                          ),
                        ),
                      ),
                    );
                  }

                  Future<void> onShare(Rect origin) async {
                    await Share.share(link.url, sharePositionOrigin: origin);
                  }

                  Future<void> onShareQr(Rect origin) async {
                    if (_sharingQr) return;
                    setState(() {
                      _sharingQr = true;
                    });
                    try {
                      final qr = await _loadQr();
                      if (!mounted) return;
                      setState(() {
                        _qrFuture = Future.value(qr);
                      });
                      final qrUrl =
                          qr.urlLarge.isNotEmpty ? qr.urlLarge : qr.urlLatest;
                      final file = await _downloadQrToXFile(
                        qrUrl,
                        fallbackCode: widget.eventCode,
                      );
                      await Share.shareXFiles([file],
                          sharePositionOrigin: origin);
                    } catch (error, stackTrace) {
                      debugPrint('Failed to share event QR: $error');
                      debugPrintStack(stackTrace: stackTrace);
                      if (!context.mounted) return;
                      ScaffoldMessenger.of(context).showSnackBar(
                        const SnackBar(
                          content: Text(
                              'No se pudo compartir el QR. Intenta nuevamente.'),
                        ),
                      );
                    } finally {
                      if (context.mounted) {
                        setState(() {
                          _sharingQr = false;
                        });
                      }
                    }
                  }

                  Future<void> onToggle(bool enabled) async {
                    if (_updatingInviteLink) return;
                    setState(() {
                      _updatingInviteLink = true;
                    });
                    try {
                      final updated = await context
                          .read<EventsRepository>()
                          .setInviteLinkEnabled(widget.eventId, enabled);
                      if (!context.mounted) return;
                      setState(() {
                        _inviteLinkFuture = Future.value(updated);
                      });
                      events.select(widget.eventId);
                    } catch (_) {
                      if (!context.mounted) return;
                      ScaffoldMessenger.of(context).showSnackBar(
                        SnackBar(
                          content: Text(
                            t.translate(
                              'event_detail.invite_link_update_failed',
                              fallback: 'Failed to update invite link.',
                            ),
                          ),
                        ),
                      );
                    } finally {
                      if (context.mounted) {
                        setState(() {
                          _updatingInviteLink = false;
                        });
                      }
                    }
                  }

                  return Padding(
                    padding: const EdgeInsets.only(bottom: 12),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Row(
                          children: [
                            Expanded(
                              child: Text(
                                t.translate(
                                  'event_detail.invite_by_link',
                                  fallback: 'Invite by link',
                                ),
                                style: const TextStyle(
                                  fontWeight: FontWeight.w900,
                                ),
                              ),
                            ),
                            if (widget.isOwner)
                              Switch(
                                value: link.enabled,
                                onChanged:
                                    _updatingInviteLink ? null : onToggle,
                              ),
                          ],
                        ),
                        if (!link.enabled)
                          Text(
                            t.translate(
                              'event_detail.link_disabled',
                              fallback: 'Link is disabled.',
                            ),
                            style: TextStyle(
                              color: OnesColors.black.withOpacity(0.55),
                              fontWeight: FontWeight.w700,
                            ),
                          ),
                        const SizedBox(height: 10),
                        Row(
                          children: [
                            Expanded(
                              child: FilledButton(
                                style: FilledButton.styleFrom(
                                  backgroundColor: OnesColors.purpleMid,
                                  foregroundColor: OnesColors.white,
                                  padding:
                                      const EdgeInsets.symmetric(vertical: 12),
                                  shape: const RoundedRectangleBorder(
                                    borderRadius: const BorderRadius.all(
                                        Radius.circular(12)),
                                  ),
                                ),
                                onPressed: canUseLink ? onCopy : null,
                                child: Text(
                                  t.translate(
                                    'event_detail.copy_link',
                                    fallback: 'Copy link',
                                  ),
                                  style: const TextStyle(
                                    fontWeight: FontWeight.w900,
                                  ),
                                ),
                              ),
                            ),
                            const SizedBox(width: 10),
                            Expanded(
                              child: Builder(
                                builder: (buttonContext) => FilledButton(
                                  style: FilledButton.styleFrom(
                                    backgroundColor: OnesColors.surfaceMuted,
                                    foregroundColor: OnesColors.black,
                                    padding: const EdgeInsets.symmetric(
                                        vertical: 12),
                                    shape: const RoundedRectangleBorder(
                                      borderRadius: const BorderRadius.all(
                                          Radius.circular(12)),
                                    ),
                                  ),
                                  onPressed: canUseLink
                                      ? () => onShare(
                                          shareOriginRect(buttonContext))
                                      : null,
                                  child: Text(
                                    t.translate(
                                      'event_detail.share_link',
                                      fallback: 'Share',
                                    ),
                                    style: const TextStyle(
                                      fontWeight: FontWeight.w900,
                                    ),
                                  ),
                                ),
                              ),
                            ),
                          ],
                        ),
                        const SizedBox(height: 16),
                        const Divider(),
                        const SizedBox(height: 16),
                        FutureBuilder<EventQrInfo>(
                          future: _qrFuture,
                          builder: (context, snapQr) {
                            if (snapQr.connectionState ==
                                ConnectionState.waiting) {
                              return const SizedBox.shrink();
                            }
                            final qr = snapQr.data;
                            if (snapQr.hasError ||
                                qr == null ||
                                (qr.urlLatest.isEmpty &&
                                    (widget.eventCode == null ||
                                        widget.eventCode!.isEmpty))) {
                              return const SizedBox.shrink();
                            }
                            final localCodeQr = qr.urlLatest.isEmpty;
                            final previewUrl = qr.urlSmall ?? qr.urlLatest;
                            return Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Row(
                                  children: [
                                    const Icon(Icons.qr_code_2_outlined,
                                        size: 20),
                                    const SizedBox(width: 8),
                                    Text(
                                      t.translate('event_detail.event_qr',
                                          fallback: 'QR del evento'),
                                      style: const TextStyle(
                                          fontWeight: FontWeight.w900),
                                    ),
                                  ],
                                ),
                                const SizedBox(height: 8),
                                Row(
                                  crossAxisAlignment: CrossAxisAlignment.center,
                                  children: [
                                    SizedBox(
                                      width: 160,
                                      height: 200,
                                      child: ClipRRect(
                                        borderRadius: BorderRadius.circular(4),
                                        child: localCodeQr
                                            ? QrImageView(
                                                data: widget.eventCode!,
                                                size: 160,
                                              )
                                            : Image.network(
                                                previewUrl,
                                                fit: BoxFit.contain,
                                                errorBuilder: (_, __, ___) =>
                                                    const SizedBox(
                                                  width: 160,
                                                  height: 200,
                                                ),
                                              ),
                                      ),
                                    ),
                                    const SizedBox(width: 12),
                                    Expanded(
                                      child: Column(
                                        crossAxisAlignment:
                                            CrossAxisAlignment.start,
                                        children: [
                                          Text(
                                            widget.title,
                                            style: const TextStyle(
                                              fontWeight: FontWeight.w900,
                                            ),
                                          ),
                                          if (widget.eventCode != null &&
                                              widget.eventCode!.isNotEmpty) ...[
                                            const SizedBox(height: 4),
                                            Text(
                                              'Código: ${widget.eventCode!}',
                                              style: TextStyle(
                                                fontWeight: FontWeight.w800,
                                                color: OnesColors.black
                                                    .withOpacity(0.75),
                                              ),
                                            ),
                                          ],
                                          const SizedBox(height: 8),
                                          Text(
                                            t.translate(
                                                'event_detail.scan_to_join',
                                                fallback:
                                                    'Escanéame para unirme'),
                                            style: TextStyle(
                                              color: OnesColors.black
                                                  .withOpacity(0.65),
                                              fontWeight: FontWeight.w700,
                                            ),
                                          ),
                                          const SizedBox(height: 10),
                                          Wrap(
                                            spacing: 10,
                                            runSpacing: 10,
                                            children: [
                                              OutlinedButton(
                                                onPressed: () {
                                                  showDialog(
                                                    context: context,
                                                    builder: (_) => Dialog(
                                                      child: InteractiveViewer(
                                                        child: localCodeQr
                                                            ? QrImageView(
                                                                data: widget
                                                                    .eventCode!,
                                                                size: 400,
                                                              )
                                                            : Image.network(
                                                                qr.urlLarge
                                                                        .isNotEmpty
                                                                    ? qr.urlLarge
                                                                    : qr.urlLatest,
                                                                fit: BoxFit
                                                                    .contain,
                                                                errorBuilder: (_,
                                                                        __,
                                                                        ___) =>
                                                                    const SizedBox(),
                                                              ),
                                                      ),
                                                    ),
                                                  );
                                                },
                                                child: Text(t.translate(
                                                    'event_detail.view_full',
                                                    fallback:
                                                        'Ver tamaño completo')),
                                              ),
                                              Builder(
                                                builder: (buttonContext) =>
                                                    OutlinedButton(
                                                  onPressed: _sharingQr
                                                      ? null
                                                      : () => onShareQr(
                                                          shareOriginRect(
                                                              buttonContext)),
                                                  child: Text(t.translate(
                                                      'event_detail.share_qr',
                                                      fallback:
                                                          'Compartir QR')),
                                                ),
                                              ),
                                            ],
                                          ),
                                        ],
                                      ),
                                    ),
                                  ],
                                ),
                              ],
                            );
                          },
                        ),
                      ],
                    ),
                  );
                },
              ),
              const SizedBox(height: 16),
              const Divider(),
              const SizedBox(height: 16),
              Text(
                t.translate(
                  'event_detail.invite_by_email',
                  fallback: 'Invitar por correo',
                ),
                style: const TextStyle(fontWeight: FontWeight.w900),
              ),
              const SizedBox(height: 10),
              OnesTextField(
                controller: _emailController,
                hintText: t.translate(
                  'event_detail.email_required_hint',
                  fallback: 'Email (required)',
                ),
                keyboardType: TextInputType.emailAddress,
                textInputAction: TextInputAction.done,
                contentPadding:
                    const EdgeInsets.symmetric(horizontal: 12, vertical: 12),
                fillColor: OnesColors.white,
                borderSide: BorderSide.none,
                onSubmitted: (_) {
                  _addInvitee();
                },
              ),
              if (_inviteError != null) ...[
                const SizedBox(height: 10),
                Text(
                  _inviteError!,
                  style: const TextStyle(
                    color: OnesColors.danger,
                    fontWeight: FontWeight.w700,
                  ),
                ),
              ],
              const SizedBox(height: 10),
              SizedBox(
                width: double.infinity,
                child: FilledButton(
                  style: FilledButton.styleFrom(
                    backgroundColor: OnesColors.purpleMid,
                    foregroundColor: OnesColors.white,
                    padding: const EdgeInsets.symmetric(vertical: 12),
                    shape: const RoundedRectangleBorder(
                      borderRadius: const BorderRadius.all(Radius.circular(12)),
                    ),
                  ),
                  onPressed: () {
                    _addInvitee();
                  },
                  child: Text(
                    t.translate(
                      'event_detail.action_invite',
                      fallback: 'Invite',
                    ),
                    style: const TextStyle(fontWeight: FontWeight.w900),
                  ),
                ),
              ),
            ],
            const SizedBox(height: 16),
            const Divider(),
            const SizedBox(height: 16),
            Row(
              children: [
                const Icon(Icons.groups_outlined, size: 18),
                const SizedBox(width: 6),
                Text(
                  t.translate(
                    'event_detail.guests',
                    fallback: 'Guests',
                  ),
                  style: const TextStyle(fontWeight: FontWeight.w900),
                ),
              ],
            ),
            const SizedBox(height: 8),
            FutureBuilder<List<EventGuest>>(
              future: _guestsFuture,
              builder: (context, snapshot) {
                final guests = snapshot.data;
                if (snapshot.connectionState == ConnectionState.waiting) {
                  return const Padding(
                    padding: EdgeInsets.symmetric(vertical: 8),
                    child: LinearProgressIndicator(),
                  );
                }

                if (snapshot.hasError) {
                  return Text(
                    t.translate(
                      'event_detail.error_load_guests',
                      fallback: 'Failed to load guests.',
                    ),
                    style: TextStyle(color: OnesColors.black.withOpacity(0.55)),
                  );
                }

                if (guests == null || guests.isEmpty) {
                  return Text(
                    t.translate(
                      'event_detail.no_guests_yet',
                      fallback: 'No guests yet.',
                    ),
                    style: TextStyle(color: OnesColors.black.withOpacity(0.55)),
                  );
                }

                return ListView.separated(
                  itemCount: guests.length,
                  physics: const NeverScrollableScrollPhysics(),
                  shrinkWrap: true,
                  separatorBuilder: (_, __) => Divider(
                    height: 14,
                    color: OnesColors.black.withOpacity(0.06),
                  ),
                  itemBuilder: (context, index) {
                    final g = guests[index];
                    final title = (g.displayName != null &&
                            g.displayName!.trim().isNotEmpty)
                        ? g.displayName!.trim()
                        : (g.email ?? '-');
                    final subtitle = g.email ?? '';

                    final isOwner = g.role == 'owner';
                    final statusText = isOwner
                        ? t.translate(
                            'event_detail.guest_status_owner',
                            fallback: 'Owner',
                          )
                        : switch (g.status) {
                            'accepted' => t.translate(
                                'event_detail.guest_status_accepted',
                                fallback: 'Accepted',
                              ),
                            'rejected' => t.translate(
                                'event_detail.guest_status_rejected',
                                fallback: 'Rejected',
                              ),
                            'invited' => t.translate(
                                'event_detail.guest_status_invited',
                                fallback: 'Invited',
                              ),
                            _ => g.status,
                          };

                    final statusBg = isOwner
                        ? OnesColors.purpleMid
                        : switch (g.status) {
                            'accepted' => OnesColors.green,
                            'rejected' => OnesColors.danger,
                            _ => OnesColors.yellowSoft,
                          };

                    return Row(
                      crossAxisAlignment: CrossAxisAlignment.center,
                      children: [
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text(
                                title,
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                                style: const TextStyle(
                                  fontWeight: FontWeight.w900,
                                ),
                              ),
                              if (subtitle.isNotEmpty)
                                Text(
                                  subtitle,
                                  maxLines: 1,
                                  overflow: TextOverflow.ellipsis,
                                  style: TextStyle(
                                    color: OnesColors.black.withOpacity(0.55),
                                    fontWeight: FontWeight.w700,
                                  ),
                                ),
                            ],
                          ),
                        ),
                        const SizedBox(width: 10),
                        Container(
                          padding: const EdgeInsets.symmetric(
                              horizontal: 12, vertical: 8),
                          decoration: BoxDecoration(
                            color: statusBg,
                            borderRadius: BorderRadius.circular(999),
                          ),
                          child: Text(
                            statusText,
                            style: const TextStyle(
                              color: OnesColors.white,
                              fontWeight: FontWeight.w900,
                            ),
                          ),
                        ),
                      ],
                    );
                  },
                );
              },
            ),
          ],
        ),
        if (widget.isOwner) ...[
          const SizedBox(height: 8),
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16),
            child: SizedBox(
              width: double.infinity,
              child: OutlinedButton.icon(
                style: OutlinedButton.styleFrom(
                  foregroundColor: OnesColors.danger,
                  side: const BorderSide(color: OnesColors.danger),
                  padding: const EdgeInsets.symmetric(vertical: 14),
                ),
                icon: const Icon(Icons.delete_forever_outlined),
                label: Text(
                  t.translate(
                    'event_detail.action_delete_event',
                    fallback: 'Eliminar evento',
                  ),
                ),
                onPressed: () => _confirmDeleteEvent(context),
              ),
            ),
          ),
        ],
        const SizedBox(height: 100),
      ],
    );
  }

  Future<void> _confirmDeleteEvent(BuildContext context) async {
    final t = context.read<TranslationsService>();
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (_) => AlertDialog(
        title: Text(
          t.translate(
            'event_detail.delete_event_title',
            fallback: 'Eliminar evento',
          ),
        ),
        content: Text(
          t.translate(
            'event_detail.delete_event_body',
            fallback:
                'Se eliminar├ín todas las fotos, invitaciones y datos del evento. Esta acci├│n no se puede deshacer.',
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(context).pop(false),
            child: Text(
              t.translate('event_detail.action_cancel', fallback: 'Cancelar'),
            ),
          ),
          TextButton(
            style: TextButton.styleFrom(foregroundColor: OnesColors.danger),
            onPressed: () => Navigator.of(context).pop(true),
            child: Text(
              t.translate(
                'event_detail.action_delete_event',
                fallback: 'Eliminar',
              ),
            ),
          ),
        ],
      ),
    );

    if (confirmed != true) return;
    if (!context.mounted) return;

    showDialog(
      context: context,
      barrierDismissible: false,
      builder: (_) => const PopScope(
        canPop: false,
        child: Center(child: CircularProgressIndicator()),
      ),
    );

    try {
      await context.read<EventsController>().deleteEvent(widget.eventId);
      if (!context.mounted) return;
      Navigator.of(context).pop();
      Navigator.of(context).pop();
    } on EventHasGuestPhotosException {
      if (!context.mounted) return;
      Navigator.of(context).pop();
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(
            t.translate(
              'event_detail.delete_event_error_guest_photos',
              fallback:
                  'No puedes eliminar el evento porque hay fotos de otros invitados.',
            ),
          ),
        ),
      );
    } catch (_) {
      if (!context.mounted) return;
      Navigator.of(context).pop();
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(
            t.translate(
              'event_detail.delete_event_error_generic',
              fallback: 'Error al eliminar el evento. Intenta de nuevo.',
            ),
          ),
        ),
      );
    }
  }
}
