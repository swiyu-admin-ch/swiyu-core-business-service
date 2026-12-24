package ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding;

import static ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding.TrustOnboardingSubmissionType.*;

import ch.admin.bj.swiyu.core.business.common.domain.*;
import ch.admin.bj.swiyu.core.business.common.domain.BusinessPartnerType;
import ch.admin.bj.swiyu.core.business.common.i18n.ValidLocalizedMap;
import com.google.common.annotations.VisibleForTesting;
import jakarta.annotation.Nullable;
import jakarta.persistence.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

@EqualsAndHashCode
@Entity
@Getter
@EntityListeners(AuditingEntityListener.class)
public class TrustOnboardingSubmission {

    @Embedded
    @Valid
    @NotNull
    private final AuditMetadata auditMetadata = new AuditMetadata();

    @Nullable
    private Instant submittedAt;

    /** How often the submission was submitted; more than zero means the next submit is a resubmission. */
    private int submissionCount;

    @NotNull
    private Instant initiatedAt;

    @Nullable
    private Instant resubmitRequiredUntil;

    @Getter
    @Column(columnDefinition = "jsonb")
    @JdbcTypeCode(SqlTypes.JSON)
    private List<@Valid ProofOfPossession> proofOfPossessions;

    @Getter
    @Id
    private UUID id;

    @NotNull
    private UUID partnerId;

    @Version
    @NotNull
    private Long version;

    @Getter
    @ValidLocalizedMap
    @Column(columnDefinition = "jsonb")
    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String, @NotBlank @Size(max = 255) String> entityName;

    @Getter
    @Embedded
    @AttributeOverride(name = "street", column = @Column(name = "entity_street"))
    @AttributeOverride(name = "postalCode", column = @Column(name = "entity_postal_code"))
    @AttributeOverride(name = "city", column = @Column(name = "entity_city"))
    @AttributeOverride(name = "country", column = @Column(name = "entity_country"))
    @Valid
    private Address entityAddress;

    @Getter
    private String entityEmail;

    @Getter
    @Embedded
    @AttributeOverride(name = "phone", column = @Column(name = "contact_phone"))
    @AttributeOverride(name = "email", column = @Column(name = "contact_email"))
    @AttributeOverride(name = "firstName", column = @Column(name = "contact_first_name"))
    @AttributeOverride(name = "lastName", column = @Column(name = "contact_last_name"))
    @AttributeOverride(name = "correspondingLanguage", column = @Column(name = "contact_corresponding_language"))
    @Valid
    private Contact contactPerson;

    @Getter
    @Enumerated(EnumType.STRING)
    private SigningRule signingRule;

    @Getter
    @Column(columnDefinition = "jsonb")
    @JdbcTypeCode(SqlTypes.JSON)
    private List<@Valid Signatory> signatories;

    @Getter
    private String uid;

    @Getter
    private Boolean isRegisteredInCommercialRegister; // 'Handelsregistereintrag'

    @NotNull
    @Enumerated(EnumType.STRING)
    private TrustOnboardingSubmissionStatus status;

    @Getter
    @NotNull
    @Enumerated(EnumType.STRING)
    private TrustOnboardingSubmissionType type;

    @Getter
    @Enumerated(EnumType.STRING)
    private TrustOnboardingRejectReason rejectReason;

    @Getter
    @Enumerated(EnumType.STRING)
    private TrustOnboardingDeclineReason declineReason;

    @Getter
    private String partnerNote;

    @Getter
    @NotNull
    @Enumerated(EnumType.STRING)
    private BusinessPartnerType requestedPartnerType;

    @Getter
    @Embedded
    @Valid
    @AttributeOverride(name = "fullySignedDocumentId", column = @Column(name = "declaration_of_intent_document_id"))
    @AttributeOverride(
        name = "validationReport",
        column = @Column(name = "declaration_of_intent_validation_report", columnDefinition = "jsonb")
    )
    private DeclarationOfIntent declarationOfIntent;

    protected TrustOnboardingSubmission() {
        // JPA
    }

    /**
     * Default constructor that creates a TrustOnboardingSubmission of type REGISTRATION.
     */
    public TrustOnboardingSubmission( // NOSONAR
        UUID id,
        UUID partnerId,
        Map<String, String> entityName,
        Address entityAddress,
        String entityEmail,
        Contact contactPerson,
        String uid,
        Boolean isRegisteredInCommercialRegister,
        List<ProofOfPossession> proofOfPossessions,
        BusinessPartnerType requestedPartnerType,
        SigningRule signingRule,
        List<Signatory> signatories
    ) {
        this(
            REGISTRATION,
            id,
            partnerId,
            entityName,
            entityAddress,
            entityEmail,
            contactPerson,
            uid,
            isRegisteredInCommercialRegister,
            proofOfPossessions,
            requestedPartnerType,
            signingRule,
            signatories
        );
    }

    /**
     * Generic Constructor for all types.
     */
    public TrustOnboardingSubmission( // NOSONAR
        TrustOnboardingSubmissionType type,
        UUID id,
        UUID partnerId,
        Map<String, String> entityName,
        Address entityAddress,
        String entityEmail,
        Contact contactPerson,
        String uid,
        Boolean isRegisteredInCommercialRegister,
        List<ProofOfPossession> proofOfPossessions,
        BusinessPartnerType requestedPartnerType,
        SigningRule signingRule,
        List<Signatory> signatories
    ) {
        this.id = id;
        this.partnerId = partnerId;
        this.entityName = entityName;
        this.entityAddress = entityAddress;
        this.entityEmail = entityEmail;
        this.contactPerson = contactPerson;
        this.uid = uid;
        this.isRegisteredInCommercialRegister = isRegisteredInCommercialRegister;
        this.proofOfPossessions = proofOfPossessions;
        this.status = TrustOnboardingSubmissionStatus.UNSUBMITTED;
        this.initiatedAt = Instant.now();
        this.requestedPartnerType = requestedPartnerType;
        this.signingRule = signingRule;
        this.signatories = signatories;
        this.type = type;
    }

    public void markAsSubmitted() {
        this.submissionCount = effectiveSubmissionCount() + 1;
        this.status = TrustOnboardingSubmissionStatus.SUBMITTED;
        this.submittedAt = Instant.now();
    }

    /**
     * Whether the submission was submitted before. The status cannot tell: it returns to UNSUBMITTED while the partner
     * edits the submission after an information request.
     */
    public boolean isResubmission() {
        return effectiveSubmissionCount() > 0;
    }

    /** Previous CBS versions can still submit without writing the counter during the expand phase. */
    private int effectiveSubmissionCount() {
        return Math.max(submissionCount, submittedAt == null ? 0 : 1);
    }

    public void markAsRejected(TrustOnboardingRejectReason rejectReason) {
        this.status = TrustOnboardingSubmissionStatus.REJECTED;
        this.rejectReason = rejectReason;
    }

    public void markAsSucceeded() {
        this.status = TrustOnboardingSubmissionStatus.SUCCEEDED;
    }

    public void markAsInformationRequested(String partnerNote) {
        this.status = TrustOnboardingSubmissionStatus.INFORMATION_REQUESTED;
        this.partnerNote = partnerNote;
        this.proofOfPossessions = this.proofOfPossessions.stream().map(ProofOfPossession::toNotSupplied).toList();
    }

    public void markAsInformationRequested(Instant resubmitRequiredUntil, String partnerNote) {
        this.status = TrustOnboardingSubmissionStatus.INFORMATION_REQUESTED;
        this.resubmitRequiredUntil = resubmitRequiredUntil;
        this.partnerNote = partnerNote;
        this.proofOfPossessions = this.proofOfPossessions.stream().map(ProofOfPossession::toNotSupplied).toList();
    }

    public void markAsResubmitted(Instant resubmitRequiredUntil, String partnerNote) {
        this.status = TrustOnboardingSubmissionStatus.RESUBMITTED;
        this.resubmitRequiredUntil = resubmitRequiredUntil;
        this.partnerNote = partnerNote;
        this.proofOfPossessions = this.proofOfPossessions.stream().map(ProofOfPossession::toNotSupplied).toList();
    }

    public void markAsUnsubmitted() {
        this.status = TrustOnboardingSubmissionStatus.UNSUBMITTED;
    }

    public void updateDeclarationOfIntent(DeclarationOfIntent declarationOfIntent) {
        this.declarationOfIntent = declarationOfIntent;
    }

    // Only clear the DOI if the deleted document is actually the referenced one.
    // Deleting any other document on this submission must not wipe the DOI reference.
    public void removeDeclarationOfIntent(UUID documentId) {
        if (
            this.declarationOfIntent != null && documentId.equals(this.declarationOfIntent.getFullySignedDocumentId())
        ) {
            this.declarationOfIntent = null;
        }
    }

    public void updateForTypeRegistration( // NOSONAR
        Map<String, String> entityName,
        Address entityAddress,
        String entityEmail,
        Contact contactPerson,
        String uid,
        List<ProofOfPossession> proofOfPossession,
        BusinessPartnerType requestedPartnerType,
        SigningRule signingRule,
        List<Signatory> signatories,
        boolean isRegisteredInCommercialRegister
    ) {
        validateCanUpdate(REGISTRATION);
        this.entityName = entityName;
        this.entityAddress = entityAddress;
        this.entityEmail = entityEmail;
        this.contactPerson = contactPerson;
        this.uid = uid;
        this.proofOfPossessions = proofOfPossession;
        this.requestedPartnerType = requestedPartnerType;
        this.signingRule = signingRule;
        this.signatories = signatories;
        this.isRegisteredInCommercialRegister = isRegisteredInCommercialRegister;
    }

    /**
     * Similar to updateForTypeRegistration but on profile change it is not allowed to change the uid.
     */
    public void updateForTypeProfileChange( // NOSONAR
        Map<String, String> entityName,
        Address entityAddress,
        String entityEmail,
        Contact contactPerson,
        List<ProofOfPossession> proofOfPossession,
        BusinessPartnerType requestedPartnerType,
        SigningRule signingRule,
        List<Signatory> signatories,
        Boolean isRegisteredInCommercialRegister
    ) {
        validateCanUpdate(PROFILE_CHANGE_VOLUNTARY, PROFILE_CHANGE_MANDATORY);
        this.entityName = entityName;
        this.entityAddress = entityAddress;
        this.entityEmail = entityEmail;
        this.contactPerson = contactPerson;
        this.proofOfPossessions = proofOfPossession;
        this.requestedPartnerType = requestedPartnerType;
        this.signingRule = signingRule;
        this.signatories = signatories;
        // The caller resolved "requested or keep stored" already, so this is a plain assignment.
        this.isRegisteredInCommercialRegister = isRegisteredInCommercialRegister;
    }

    /**
     * When submitting a renewal only few fields are allowed to be updated.
     */
    public void updateForTypeRenewal(
        Address entityAddress,
        String entityEmail,
        Contact contactPerson,
        List<ProofOfPossession> proofOfPossession
    ) {
        validateCanUpdate(RENEWAL);
        this.entityAddress = entityAddress;
        this.entityEmail = entityEmail;
        this.contactPerson = contactPerson;
        this.proofOfPossessions = proofOfPossession;
    }

    public void submitProofOfPossessions(List<ProofOfPossession> proofOfPossessions) {
        this.proofOfPossessions = proofOfPossessions;
    }

    @VisibleForTesting
    public void setInitiatedAt(Instant initiatedAt) {
        this.initiatedAt = initiatedAt;
    }

    /** Marks a submission that was never submitted within its time limit as timed out. */
    public void markAsExpired() {
        this.status = TrustOnboardingSubmissionStatus.UNSUBMITTED_TIMEOUT;
    }

    public boolean isRenewal() {
        return RENEWAL.equals(this.type);
    }

    /**
     * Validates that the submission is in status UNSUBMITTED and is of one of the given types.
     */
    private void validateCanUpdate(TrustOnboardingSubmissionType... allowedCurrentTypes) {
        if (status != TrustOnboardingSubmissionStatus.UNSUBMITTED) {
            throw new IllegalStateException(
                "Cannot update TrustOnboardingSubmission. The current status is " +
                    this.status +
                    ". Allowed status is " +
                    TrustOnboardingSubmissionStatus.UNSUBMITTED
            );
        }
        for (TrustOnboardingSubmissionType allowed : allowedCurrentTypes) {
            if (this.type == allowed) {
                return;
            }
        }
        throw new IllegalStateException( // must be a bug in implementation
            "Cannot update TrustOnboardingSubmission. The current type is " +
                this.type +
                ". Allowed types are " +
                Arrays.toString(allowedCurrentTypes)
        );
    }
}
