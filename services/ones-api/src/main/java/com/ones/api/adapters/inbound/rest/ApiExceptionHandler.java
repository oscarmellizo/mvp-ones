package com.ones.api.adapters.inbound.rest;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.ones.api.application.events.CoverPreviewNotFoundException;
import com.ones.api.application.events.CoverReservationExpiredException;
import com.ones.api.application.events.CoverReservationNotFoundException;
import com.ones.api.application.events.AiConfigurationException;
import com.ones.api.application.events.AiImageGenerationException;
import com.ones.api.application.events.EventCoverNotFoundException;
import com.ones.api.application.events.EventForbiddenException;
import com.ones.api.application.collections.CollectionForbiddenException;
import com.ones.api.application.collections.CollectionNotFoundException;
import com.ones.api.application.collections.CollectionConflictException;
import com.ones.api.application.collections.CollectionJoinRateLimitException;
import com.ones.api.application.events.EventHasGuestPhotosException;
import com.ones.api.application.events.EventNotFoundException;
import com.ones.api.application.events.ports.ObjectNotFoundException;
import com.ones.api.application.frames.FrameAssetNotFoundException;
import com.ones.api.application.frames.FrameNotFoundException;
import com.ones.api.application.events.invitelink.EventInviteLinkClosedException;
import com.ones.api.application.invitations.InvitationClosedException;
import com.ones.api.application.invitations.InvitationNotFoundException;
import com.ones.api.application.photos.PhotoNotFoundException;
import com.ones.api.application.photos.PhotoNotOwnedException;
import com.ones.api.application.photos.PhotoSharedException;
import com.ones.api.application.secret_santa.SecretSantaConflictException;
import com.ones.api.application.secret_santa.SecretSantaForbiddenException;
import com.ones.api.application.secret_santa.SecretSantaNotFoundException;
import com.ones.api.application.users.EmailConflictException;
import com.ones.api.application.masterevents.MasterEventConflictException;
import com.ones.api.application.masterevents.MasterEventNotFoundException;
import com.ones.api.application.masterevents.MasterEventValidationException;

import software.amazon.awssdk.services.dynamodb.model.DynamoDbException;

@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(MasterEventNotFoundException.class)
    public ResponseEntity<Map<String, Object>> masterEventNotFound(MasterEventNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of(
                "error", "master_event_not_found",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(MasterEventConflictException.class)
    public ResponseEntity<Map<String, Object>> masterEventConflict(MasterEventConflictException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                "error", "master_event_conflict",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(MasterEventValidationException.class)
    public ResponseEntity<Map<String, Object>> masterEventValidation(MasterEventValidationException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                "error", "master_event_invalid",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(EventNotFoundException.class)
    public ResponseEntity<Map<String, Object>> notFound(EventNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of(
                "error", "not_found",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(EventForbiddenException.class)
    public ResponseEntity<Map<String, Object>> forbidden(EventForbiddenException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                "error", "forbidden",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(SecretSantaConflictException.class)
    public ResponseEntity<Map<String, Object>> secretSantaConflict(SecretSantaConflictException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                "error", "secret_santa_conflict",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(SecretSantaForbiddenException.class)
    public ResponseEntity<Map<String, Object>> secretSantaForbidden(SecretSantaForbiddenException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                "error", "secret_santa_forbidden",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(SecretSantaNotFoundException.class)
    public ResponseEntity<Map<String, Object>> secretSantaNotFound(SecretSantaNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of(
                "error", "secret_santa_not_found",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(CollectionNotFoundException.class)
    public ResponseEntity<Map<String, Object>> collectionNotFound(CollectionNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of(
                "error", "not_found",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(CollectionForbiddenException.class)
    public ResponseEntity<Map<String, Object>> collectionForbidden(CollectionForbiddenException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                "error", "forbidden",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(CollectionConflictException.class)
    public ResponseEntity<Map<String, Object>> collectionConflict(CollectionConflictException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                "error", "collection_conflict",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(CollectionJoinRateLimitException.class)
    public ResponseEntity<Map<String, Object>> collectionJoinRateLimit(CollectionJoinRateLimitException ex) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of(
                "error", "rate_limited",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler({CoverPreviewNotFoundException.class, CoverReservationNotFoundException.class, EventCoverNotFoundException.class})
    public ResponseEntity<Map<String, Object>> notFound(RuntimeException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of(
                "error", "not_found",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler({FrameNotFoundException.class, FrameAssetNotFoundException.class})
    public ResponseEntity<Map<String, Object>> frameNotFound(RuntimeException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of(
                "error", "not_found",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(CoverReservationExpiredException.class)
    public ResponseEntity<Map<String, Object>> badRequest(CoverReservationExpiredException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                "error", "bad_request",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler({AiConfigurationException.class, AiImageGenerationException.class})
    public ResponseEntity<Map<String, Object>> aiUnavailable(RuntimeException ex) {
        log.warn("AI unavailable", ex);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                "error", "ai_unavailable",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(InvitationNotFoundException.class)
    public ResponseEntity<Map<String, Object>> invitationNotFound(InvitationNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of(
                "error", "not_found",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(InvitationClosedException.class)
    public ResponseEntity<Map<String, Object>> invitationClosed(InvitationClosedException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                "error", "bad_request",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(PhotoNotFoundException.class)
    public ResponseEntity<Map<String, Object>> photoNotFound(PhotoNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of(
                "error", "not_found",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(PhotoNotOwnedException.class)
    public ResponseEntity<Map<String, Object>> photoNotOwned(PhotoNotOwnedException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                "error", "photo_not_owned",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(PhotoSharedException.class)
    public ResponseEntity<Map<String, Object>> photoShared(PhotoSharedException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                "error", "photo_is_shared",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(EmailConflictException.class)
    public ResponseEntity<Map<String, Object>> emailConflict(EmailConflictException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                "code", "EMAIL_CONFLICT",
                "error", "email_conflict",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(EventHasGuestPhotosException.class)
    public ResponseEntity<Map<String, Object>> eventHasGuestPhotos(EventHasGuestPhotosException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                "error", "event_has_guest_photos",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(EventInviteLinkClosedException.class)
    public ResponseEntity<Map<String, Object>> gone(EventInviteLinkClosedException ex) {
        return ResponseEntity.status(HttpStatus.GONE).body(Map.of(
                "error", "gone",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> validation(MethodArgumentNotValidException ex) {
        List<Map<String, Object>> details = ex.getBindingResult()
                .getFieldErrors()
                .stream()
                .map(ApiExceptionHandler::toFieldErrorDetail)
                .toList();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", "bad_request");
        body.put("message", "Validation failed");
        body.put("details", details);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> illegalArgument(IllegalArgumentException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                "error", "bad_request",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Map<String, Object>> constraintViolation(ConstraintViolationException ex) {
        List<Map<String, Object>> details = ex.getConstraintViolations()
                .stream()
                .map(ApiExceptionHandler::toConstraintViolationDetail)
                .toList();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", "bad_request");
        body.put("message", "Validation failed");
        body.put("details", details);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<Map<String, Object>> handlerMethodValidation(HandlerMethodValidationException ex) {
        List<Map<String, Object>> details = ex.getAllValidationResults()
                .stream()
                .flatMap(r -> r.getResolvableErrors().stream())
                .map(err -> Map.<String, Object>of(
                        "field", "",
                        "message", err.getDefaultMessage() == null ? "Invalid value" : err.getDefaultMessage()
                ))
                .toList();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", "bad_request");
        body.put("message", "Validation failed");
        body.put("details", details);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, Object>> unauthorized(IllegalStateException ex) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of(
                "error", "unauthorized",
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(DynamoDbException.class)
    public ResponseEntity<Map<String, Object>> dynamodb(DynamoDbException ex) {
        String errorCode = ex.awsErrorDetails() == null
                ? "unknown"
                : ex.awsErrorDetails().errorCode();
        log.error("DynamoDB operation failed code={} requestId={}", errorCode, ex.requestId(), ex);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", "aws_dynamodb_error");
        body.put("message", "Database operation failed");
        if (ex.requestId() != null && !ex.requestId().isBlank()) {
            body.put("awsRequestId", ex.requestId());
        }
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }

    @ExceptionHandler(ObjectNotFoundException.class)
    public ResponseEntity<Map<String, Object>> objectNotFound(ObjectNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of(
                "error", "object_not_found",
                "message", "Photo source object was not found"
        ));
    }

    @ExceptionHandler(WebClientResponseException.class)
    public ResponseEntity<Map<String, Object>> upstream(WebClientResponseException ex) {
        String body = ex.getResponseBodyAsString();
        String suffix = (body == null || body.isBlank()) ? "" : (" Detalle: " + body);
        log.warn("Upstream HTTP call failed. status={} body={}", ex.getStatusCode().value(), body);
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of(
                "error", "upstream_error",
                "message", "Error al comunicarse con un servicio externo (HTTP " + ex.getStatusCode().value() + ")." + suffix
        ));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> unexpected(Exception ex) {
        String requestId = UUID.randomUUID().toString();
        log.error("Unhandled exception requestId={}", requestId, ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .header("X-Ones-Request-Id", requestId)
                .body(Map.of(
                "error", "internal_error",
                "message", "Ocurrió un error inesperado. Intenta nuevamente."
        ));
    }

    private static Map<String, Object> toFieldErrorDetail(FieldError e) {
        return Map.of(
                "field", e.getField(),
                "message", e.getDefaultMessage() == null ? "Invalid value" : e.getDefaultMessage()
        );
    }

    private static Map<String, Object> toConstraintViolationDetail(ConstraintViolation<?> v) {
        String path = v.getPropertyPath() != null ? v.getPropertyPath().toString() : "";
        return Map.of(
                "field", path,
                "message", v.getMessage() == null ? "Invalid value" : v.getMessage()
        );
    }
}
