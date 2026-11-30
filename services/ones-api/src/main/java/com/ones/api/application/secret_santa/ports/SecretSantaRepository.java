package com.ones.api.application.secret_santa.ports;

import java.util.List;
import java.util.Optional;
import java.util.Map;

import com.ones.api.domain.secret_santa.SecretSantaAssignment;
import com.ones.api.domain.secret_santa.SecretSantaGame;
import com.ones.api.domain.secret_santa.SecretSantaParticipant;

public interface SecretSantaRepository {

    Optional<SecretSantaGame> findGame(String eventId);

    boolean createGame(SecretSantaGame game);

    boolean saveGame(SecretSantaGame game, long expectedVersion);

    boolean saveGameWithOutbox(
            SecretSantaGame game,
            long expectedVersion,
            String outboxType,
            String actorUserId
    );

    List<Long> membershipEpochs(String eventId);

    boolean beginDrawWithMembershipFence(
            SecretSantaGame game,
            long expectedVersion,
            String actorUserId,
            List<Long> expectedMembershipEpochs
    );

    void saveSelection(String eventId, String generation, List<SecretSantaParticipant> participants);

    List<SecretSantaParticipant> listSelection(String eventId, String generation);

    boolean saveAssignment(SecretSantaAssignment assignment);

    int drawCursor(String eventId, String drawId);

    boolean advanceDrawCursor(String eventId, String drawId, int expectedCursor, int nextCursor);

    Optional<SecretSantaAssignment> findAssignment(String eventId, String drawId, String giverUserId);

    List<SecretSantaAssignment> listAssignments(String eventId, String drawId);

    boolean saveOutbox(String eventId, String drawId, String userId, String type, String email);

    String claimNotification(String eventId, String drawId, String userId, String type, String email);

    void completeNotification(String eventId, String drawId, String userId, String type, String leaseToken, String status);

    Map<String, Integer> notificationSummary(String eventId, String drawId);

    void deleteByEventId(String eventId);
}
