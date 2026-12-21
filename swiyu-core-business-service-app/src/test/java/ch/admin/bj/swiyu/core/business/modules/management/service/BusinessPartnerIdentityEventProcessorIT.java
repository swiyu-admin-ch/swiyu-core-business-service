package ch.admin.bj.swiyu.core.business.modules.management.service;

import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.businessPartnerIdentity;
import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.businessPartnerOfTypeGov;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.admin.bit.jeap.domainevent.avro.AvroDomainEventIdentity;
import ch.admin.bit.jeap.domainevent.avro.AvroDomainEventType;
import ch.admin.bit.jeap.security.test.WithJeapAuthenticationToken;
import ch.admin.bj.swiyu.core.business.common.audit.AuditPublisher;
import ch.admin.bj.swiyu.core.business.common.email.EmailCommandPublisher;
import ch.admin.bj.swiyu.core.business.modules.management.domain.BusinessPartnerIdentityStatus;
import ch.admin.bj.swiyu.core.business.modules.management.domain.pams.PamsClient;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.publisher.DomainEventPublisher;
import ch.admin.bj.swiyu.core.business.test.TestRepositories;
import ch.admin.bj.swiyu.core.business.test.container.WithAllTestContainerInitializers;
import ch.admin.bj.swiyu.messagetype.ti.BusinessPartnerIdentityDeactivatedPayload;
import ch.admin.bj.swiyu.messagetype.ti.BusinessPartnerIdentityUpdatedPayload;
import ch.admin.bj.swiyu.messagetype.ti.TiBusinessPartnerIdentityDeactivatedEvent;
import ch.admin.bj.swiyu.messagetype.ti.TiBusinessPartnerIdentityUpdatedEvent;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * The "identity expired" email is triggered here rather than inside {@code BusinessPartnerService}:
 * the publisher resolves the recipient through that very service, so publishing from within it would
 * close a bean cycle. The service only reports whether there was an identity to deactivate.
 */
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@WithAllTestContainerInitializers
@WithJeapAuthenticationToken(username = "Test")
class BusinessPartnerIdentityEventProcessorIT {

    @MockitoBean
    EmailCommandPublisher emailCommandPublisher;

    @MockitoBean
    AuditPublisher auditPublisher;

    @MockitoBean
    PamsClient pamsClient;

    @MockitoBean
    DomainEventPublisher domainEventPublisher;

    @Autowired
    BusinessPartnerIdentityEventProcessor processor;

    @Autowired
    TestRepositories repos;

    @BeforeEach
    void setUp() {
        repos.truncateTables();
    }

    @Test
    void notifiesThePartnerWhenTheIdentityWasDeactivated() {
        var partnerId = givenPartnerWithActiveIdentity();

        processor.processDeactivatedEvent(deactivatedEvent(partnerId));

        assertThat(identityStatusOf(partnerId)).isEqualTo(BusinessPartnerIdentityStatus.DEACTIVATED);
        verify(emailCommandPublisher).trustIdentityExpired(partnerId);
        // BPI changes originate from TMS - publishing the sync event here would echo them back
        verifyNoInteractions(domainEventPublisher);
    }

    @Test
    void sendsNoEmailWhenThereWasNoIdentityToDeactivate() {
        var partner = repos.businessPartner.save(businessPartnerOfTypeGov(UUID.randomUUID()));

        processor.processDeactivatedEvent(deactivatedEvent(partner.getId()));

        verifyNoInteractions(emailCommandPublisher);
    }

    @Test
    void processesARedeliveredEventOnlyOnce() {
        var partnerId = givenPartnerWithActiveIdentity();
        var event = deactivatedEvent(partnerId, UUID.randomUUID().toString());

        processor.processDeactivatedEvent(event);
        processor.processDeactivatedEvent(event);

        verify(emailCommandPublisher).trustIdentityExpired(partnerId);
    }

    @Test
    void storesTheSuspendedStatusFromAnUpdatedEvent() {
        var partnerId = givenPartnerWithActiveIdentity();

        processor.processUpdatedEvent(
            updatedEvent(partnerId, ch.admin.bj.swiyu.messagetype.ti.BusinessPartnerIdentityStatus.SUSPENDED)
        );

        var identity = repos.businessPartner.findById(partnerId).orElseThrow().getBusinessPartnerIdentity();
        assertThat(identity.getStatus()).isEqualTo(BusinessPartnerIdentityStatus.SUSPENDED);
        assertThat(identity.getUid()).isEqualTo("CHE-123.456.789");
        // a suspension is no expiry - the partner is not notified
        verifyNoInteractions(emailCommandPublisher);
        // BPI changes originate from TMS - publishing the sync event here would echo them back
        verifyNoInteractions(domainEventPublisher);
    }

    @Test
    void storesTheActiveStatusFromAnUpdatedEvent() {
        var partnerId = givenPartnerWithActiveIdentity();

        processor.processUpdatedEvent(
            updatedEvent(partnerId, ch.admin.bj.swiyu.messagetype.ti.BusinessPartnerIdentityStatus.ACTIVE)
        );

        assertThat(identityStatusOf(partnerId)).isEqualTo(BusinessPartnerIdentityStatus.ACTIVE);
    }

    private UUID givenPartnerWithActiveIdentity() {
        var partner = repos.businessPartner.save(businessPartnerOfTypeGov(UUID.randomUUID()));
        repos.businessPartnerIdentity.saveAndFlush(businessPartnerIdentity(partner.getId()));
        return repos.businessPartner.save(partner).getId();
    }

    private BusinessPartnerIdentityStatus identityStatusOf(UUID partnerId) {
        return repos.businessPartner.findById(partnerId).orElseThrow().getBusinessPartnerIdentity().getStatus();
    }

    private static TiBusinessPartnerIdentityDeactivatedEvent deactivatedEvent(UUID partnerId) {
        return deactivatedEvent(partnerId, UUID.randomUUID().toString());
    }

    /**
     * The idempotence aspect only reads the idempotence id and the message type name, so a stub is
     * enough here and avoids depending on the full Avro message envelope.
     */
    private static TiBusinessPartnerIdentityDeactivatedEvent deactivatedEvent(UUID partnerId, String idempotenceId) {
        var identity = mock(AvroDomainEventIdentity.class);
        when(identity.getIdempotenceId()).thenReturn(idempotenceId);

        var type = mock(AvroDomainEventType.class);
        when(type.getName()).thenReturn("TiBusinessPartnerIdentityDeactivatedEvent");

        var payload = new BusinessPartnerIdentityDeactivatedPayload(
            partnerId,
            ch.admin.bj.swiyu.messagetype.ti.BusinessPartnerIdentityStatus.DEACTIVATED,
            2L
        );

        var event = mock(TiBusinessPartnerIdentityDeactivatedEvent.class);
        when(event.getIdentity()).thenReturn(identity);
        when(event.getType()).thenReturn(type);
        when(event.getPayload()).thenReturn(payload);
        return event;
    }

    /**
     * Same stubbing as {@link #deactivatedEvent(UUID, String)}; the payload is a real Avro payload, so the
     * status passes through the actual message-type to domain mapping.
     */
    private static TiBusinessPartnerIdentityUpdatedEvent updatedEvent(
        UUID partnerId,
        ch.admin.bj.swiyu.messagetype.ti.BusinessPartnerIdentityStatus status
    ) {
        var identity = mock(AvroDomainEventIdentity.class);
        when(identity.getIdempotenceId()).thenReturn(UUID.randomUUID().toString());

        var type = mock(AvroDomainEventType.class);
        when(type.getName()).thenReturn("TiBusinessPartnerIdentityUpdatedEvent");

        var payload = new BusinessPartnerIdentityUpdatedPayload(
            partnerId,
            Instant.now().plusSeconds(3600),
            List.of("did:example:partner1", "did:example:partner2"),
            status,
            Instant.now(),
            "CHE-123.456.789",
            Map.of("default", "Test Partner AG"),
            2L
        );

        var event = mock(TiBusinessPartnerIdentityUpdatedEvent.class);
        when(event.getIdentity()).thenReturn(identity);
        when(event.getType()).thenReturn(type);
        when(event.getPayload()).thenReturn(payload);
        return event;
    }
}
