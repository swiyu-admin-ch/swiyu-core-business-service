package ch.admin.bj.swiyu.core.business.modules.email.service;

import static ch.admin.bj.swiyu.core.business.common.audit.AuditMapper.toAuditJson;

import ch.admin.bit.jeap.messaging.idempotence.messagehandler.IdempotentMessageHandler;
import ch.admin.bj.swiyu.core.business.common.audit.AuditPublisher;
import ch.admin.bj.swiyu.core.business.common.config.FunctionalityProperties;
import ch.admin.bj.swiyu.core.business.common.service.mapper.LanguageMapper;
import ch.admin.bj.swiyu.core.business.modules.email.domain.Email;
import ch.admin.bj.swiyu.core.business.modules.email.domain.EmailAttachment;
import ch.admin.bj.swiyu.core.business.modules.email.domain.EmailType;
import ch.admin.bj.swiyu.core.business.modules.email.exceptions.MalformedEmailCommandException;
import ch.admin.bj.swiyu.core.business.modules.payment.service.PaymentReceiptPdfService;
import ch.admin.bj.swiyu.messagetype.ti.EmailContext;
import ch.admin.bj.swiyu.messagetype.ti.TiSendEmailCommand;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns a consumed {@code TiSendEmailCommand} into a sent email.
 *
 * <p>{@code @IdempotentMessageHandler} keeps a redelivered command from sending a second email: the
 * aspect records the idempotence id before this method runs and skips the call if it is already
 * there. The record is written in this transaction, so a failing send rolls it back and the
 * redelivered command is retried cleanly - same as for the six event processors in
 * {@code modules/trust}.
 *
 * <p>SMTP is not a transaction participant, so one gap remains: a send that succeeds while the commit
 * fails leaves the email out and the record gone, and the redelivery sends it a second time. That is
 * the deliberate trade - a duplicate notification is an annoyance, a rejection that never arrives is
 * a business problem.
 *
 * <p>Receipt attachments are generated at consumption time and kept out of the notification metadata.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailCommandProcessor {

    private final SentNotificationService sentNotificationService;
    private final EmailSendService emailSendService;
    private final FunctionalityProperties functionalityProperties;
    private final AuditPublisher auditPublisher;
    private final PaymentReceiptPdfService paymentReceiptPdfService;

    @Transactional
    @IdempotentMessageHandler
    public void process(TiSendEmailCommand command) {
        if (Boolean.FALSE.equals(functionalityProperties.emailEnabled())) {
            log.info("Functionality 'email' is disabled, discarding email {}", command.getPayload().getEmailType());
            return;
        }
        var email = Email.from(command.getPayload());
        var idempotenceId = command.getIdentity().getIdempotenceId();
        if (EmailType.PAYMENT_RECEIPT.name().equals(email.emailType())) {
            var attachment = generateReceiptAttachment(idempotenceId, email, command.getPayload().getContext());
            emailSendService.send(email, List.of(attachment));
        } else {
            emailSendService.send(email);
        }
        sentNotificationService.createEmailSentNotification(idempotenceId, email);
        auditPublisher.emailSent(email.partnerId(), idempotenceId, toAuditJson(email));
    }

    private EmailAttachment generateReceiptAttachment(String idempotenceId, Email email, EmailContext context) {
        if (context == null || context.getPaymentId() == null) {
            throw new MalformedEmailCommandException(
                "Payment receipt email '%s' has no payment ID in its context.".formatted(idempotenceId)
            );
        }
        if (email.partnerId() == null) {
            throw new MalformedEmailCommandException(
                "Payment receipt email '%s' has no partner ID.".formatted(idempotenceId)
            );
        }
        var language = LanguageMapper.fromLanguageTag(context.getLocale());
        var pdf = paymentReceiptPdfService.generateReceipt(context.getPaymentId(), email.partnerId(), language);
        return new EmailAttachment(pdf.fileName(), MediaType.APPLICATION_PDF_VALUE, pdf.content());
    }
}
