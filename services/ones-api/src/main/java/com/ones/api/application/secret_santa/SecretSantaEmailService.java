package com.ones.api.application.secret_santa;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.application.secret_santa.ports.SecretSantaRepository;
import com.ones.api.domain.events.Event;
import com.ones.api.domain.secret_santa.SecretSantaGame;

import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.Body;
import software.amazon.awssdk.services.sesv2.model.Content;
import software.amazon.awssdk.services.sesv2.model.Destination;
import software.amazon.awssdk.services.sesv2.model.EmailContent;
import software.amazon.awssdk.services.sesv2.model.Message;
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest;

@Component
public class SecretSantaEmailService {

    private static final Logger log = LoggerFactory.getLogger(SecretSantaEmailService.class);

    private final SesV2Client ses;
    private final SecretSantaRepository repository;
    private final EventsRepository events;
    private final String fromAddress;
    private final String publicBaseUrl;
    private final boolean enabled;
    private final Counter sent;
    private final Counter failed;

    public SecretSantaEmailService(
            SesV2Client ses,
            SecretSantaRepository repository,
            EventsRepository events,
            MeterRegistry meterRegistry,
            @Value("${ones.email.from:}") String fromAddress,
            @Value("${ones.email.public-base-url:${ones.app.base-url:}}") String publicBaseUrl,
            @Value("${ones.email.enabled:false}") boolean enabled
    ) {
        this.ses = ses;
        this.repository = repository;
        this.events = events;
        this.fromAddress = fromAddress;
        this.publicBaseUrl = publicBaseUrl;
        this.enabled = enabled;
        this.sent = Counter.builder("ones.secret_santa.email.sent").register(meterRegistry);
        this.failed = Counter.builder("ones.secret_santa.email.failed").register(meterRegistry);
    }

    public boolean ready() {
        return enabled && fromAddress != null && !fromAddress.isBlank()
                && publicBaseUrl != null && !publicBaseUrl.isBlank();
    }

    public void deliver(String eventId, String drawId, String userId, String type, String email) {
        if (!"RESULT".equals(type) && !"CANCELLED".equals(type)) {
            throw new IllegalArgumentException("Unsupported Secret Santa email type");
        }

        String lease = repository.claimNotification(eventId, drawId, userId, type, email);
        if (lease == null) return;
        try {
            if (!ready()) {
                throw new IllegalStateException("Secret Santa email delivery is not configured");
            }
            SecretSantaGame game = repository.findGame(eventId)
                    .orElseThrow(() -> new SecretSantaNotFoundException(eventId));
            boolean current = "RESULT".equals(type)
                    ? game.status() == SecretSantaGame.Status.DRAWN && drawId.equals(game.currentDrawId())
                    : game.status() == SecretSantaGame.Status.CANCELLED && drawId.equals(game.currentDrawId());
            if (!current) {
                repository.completeNotification(eventId, drawId, userId, type, lease, "SKIPPED");
                return;
            }

            Event event = events.findById(eventId)
                    .orElseThrow(() -> new SecretSantaNotFoundException(eventId));
            String subject = "RESULT".equals(type)
                    ? "Tu resultado de Amigo Secreto está en Ones"
                    : "Actualización de Amigo Secreto en Ones";
            String destination = normalize(publicBaseUrl) + "/events/detail?eventId="
                    + URLEncoder.encode(eventId, StandardCharsets.UTF_8)
                    + "&tab=secret-santa";
            String text = "Hola,\n\n"
                    + ("RESULT".equals(type)
                            ? "Tu resultado de Amigo Secreto para \"" + event.getTitle()
                                    + "\" ya está disponible en Ones."
                            : "El sorteo de Amigo Secreto de \"" + event.getTitle() + "\" fue cancelado.")
                    + "\n\nConsulta Ones: " + destination + "\n\nEl equipo de Ones";
            String html = "<p>Hola,</p><p>"
                    + ("RESULT".equals(type)
                            ? "Tu resultado de Amigo Secreto para <strong>" + escape(event.getTitle())
                                    + "</strong> ya está disponible en Ones."
                            : "El sorteo de Amigo Secreto de <strong>" + escape(event.getTitle())
                                    + "</strong> fue cancelado.")
                    + "</p><p><a href=\"" + escape(destination) + "\">Abrir Ones</a></p>";

            ses.sendEmail(SendEmailRequest.builder()
                    .fromEmailAddress(fromAddress)
                    .destination(Destination.builder().toAddresses(email).build())
                    .content(EmailContent.builder()
                            .simple(Message.builder()
                                    .subject(Content.builder().data(subject).charset("UTF-8").build())
                                    .body(Body.builder()
                                            .text(Content.builder().data(text).charset("UTF-8").build())
                                            .html(Content.builder().data(html).charset("UTF-8").build())
                                            .build())
                                    .build())
                            .build())
                    .build());
            repository.completeNotification(eventId, drawId, userId, type, lease, "SENT");
            sent.increment();
        } catch (RuntimeException e) {
            markFailed(eventId, drawId, userId, type, lease);
            failed.increment();
            log.warn("secret_santa_email_failed eventId={} drawId={} type={} error={}",
                    eventId, drawId, type, e.getClass().getSimpleName());
            throw e;
        }
    }

    private void markFailed(String eventId, String drawId, String userId, String type, String lease) {
        try {
            repository.completeNotification(eventId, drawId, userId, type, lease, "FAILED");
        } catch (RuntimeException ignored) {
            // The queue retry can reclaim the expired lease and reconcile delivery.
        }
    }

    private static String normalize(String value) {
        return value.replaceAll("/+$", "");
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
