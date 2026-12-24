package com.ones.api.application.professionalprofiles;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.ones.api.domain.professionalprofiles.ProfessionalRole;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.Body;
import software.amazon.awssdk.services.sesv2.model.Content;
import software.amazon.awssdk.services.sesv2.model.Destination;
import software.amazon.awssdk.services.sesv2.model.EmailContent;
import software.amazon.awssdk.services.sesv2.model.Message;
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest;

@Component
public class ProfessionalAssociationEmailService {
    private static final Logger log = LoggerFactory.getLogger(ProfessionalAssociationEmailService.class);

    private final SesV2Client ses;
    private final String fromAddress;
    private final boolean enabled;
    private final Counter sent;
    private final Counter failed;

    public ProfessionalAssociationEmailService(
            SesV2Client ses,
            MeterRegistry meterRegistry,
            @Value("${ones.email.from:}") String fromAddress,
            @Value("${ones.email.enabled:false}") boolean enabled
    ) {
        this.ses = ses;
        this.fromAddress = fromAddress;
        this.enabled = enabled;
        this.sent = Counter.builder("ones.email.professional-association.sent").register(meterRegistry);
        this.failed = Counter.builder("ones.email.professional-association.failed").register(meterRegistry);
    }

    public void send(ProfessionalProfilesService.ProviderNotificationDetails details) {
        if (!enabled) return;
        if (fromAddress == null || fromAddress.isBlank()
                || details.recipientEmail() == null || details.recipientEmail().isBlank()) {
            throw new IllegalStateException("Professional association email is not fully configured");
        }
        String role = details.role() == ProfessionalRole.PHOTOGRAPHER ? "fotógrafo" : "organizador";
        String provider = details.profileName() == null || details.profileName().isBlank()
                ? "tu perfil profesional"
                : escape(details.profileName());
        String eventTitle = escape(details.eventTitle());
        String subject = "Te agregaron como " + role + " en Ones";
        String text = "Hola, tu perfil de " + role + " (" + provider + ") fue asociado al evento \""
                + details.eventTitle() + "\" en Ones. La asociación ya está activa y aparecerá en la campana "
                + "de notificaciones. No necesitas aceptar una invitación de asistente.";
        String html = "<!doctype html><html><body style=\"font-family:Arial,sans-serif;color:#202020\">"
                + "<h2>Tu perfil profesional fue asociado</h2><p>Hola,</p><p>Tu perfil de <b>"
                + role + "</b> (" + provider + ") fue asociado al evento <b>" + eventTitle
                + "</b> en Ones. La asociación ya está activa y aparecerá en la campana de notificaciones."
                + "</p><p>No necesitas aceptar una invitación de asistente.</p></body></html>";
        try {
            ses.sendEmail(SendEmailRequest.builder()
                    .fromEmailAddress(fromAddress)
                    .destination(Destination.builder().toAddresses(details.recipientEmail().trim()).build())
                    .content(EmailContent.builder().simple(Message.builder()
                            .subject(Content.builder().data(subject).charset("UTF-8").build())
                            .body(Body.builder()
                                    .text(Content.builder().data(text).charset("UTF-8").build())
                                    .html(Content.builder().data(html).charset("UTF-8").build())
                                    .build())
                            .build()).build())
                    .build());
            sent.increment();
        } catch (RuntimeException e) {
            failed.increment();
            log.error("Professional association email failed eventId={} recipient={}",
                    details.eventId(), details.recipientEmail(), e);
            throw e;
        }
    }

    private static String escape(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
