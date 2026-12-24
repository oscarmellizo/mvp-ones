import '../domain/event.dart';
import '../domain/events_repository.dart';

class CreateEventUseCase {
  final EventsRepository repository;

  CreateEventUseCase(this.repository);

  Future<Event> execute(
    String title,
    String objective,
    String location,
    DateTime startAt,
    DateTime endAt,
    String? coverReservationId,
    List<String> inviteeEmails,
    bool allowGuestInvites,
    List<String> frameIds, {
    bool includeTournament = false,
    bool includeSecretSanta = false,
    String? masterType,
    String? organizationId,
  }) {
    return repository.createEvent(
      title,
      objective,
      location,
      startAt,
      endAt,
      coverReservationId,
      inviteeEmails,
      allowGuestInvites,
      frameIds,
      includeTournament: includeTournament,
      includeSecretSanta: includeSecretSanta,
      masterType: masterType,
      organizationId: organizationId,
    );
  }
}
