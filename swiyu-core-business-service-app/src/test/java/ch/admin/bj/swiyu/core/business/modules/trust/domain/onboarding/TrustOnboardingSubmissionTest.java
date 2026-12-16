package ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding;

import static ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding.TrustOnboardingSubmissionType.PROFILE_CHANGE_VOLUNTARY;
import static ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding.TrustOnboardingSubmissionType.REGISTRATION;
import static org.assertj.core.api.Assertions.assertThat;

import ch.admin.bj.swiyu.core.business.common.domain.Address;
import ch.admin.bj.swiyu.core.business.common.domain.BusinessPartnerType;
import ch.admin.bj.swiyu.core.business.common.domain.Contact;
import ch.admin.bj.swiyu.core.business.common.domain.Language;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class TrustOnboardingSubmissionTest {

    @Test
    void newSubmission_hasDefaultTypeRegistration() {
        var submission = buildSubmission(REGISTRATION);
        assertThat(submission.getType()).isEqualTo(REGISTRATION);
    }

    @Test
    void newSubmission_isNoResubmission() {
        var submission = buildSubmission(REGISTRATION);

        assertThat(submission.getSubmissionCount()).isZero();
        assertThat(submission.isResubmission()).isFalse();
    }

    @Test
    void everySubmit_countsUp_andTheNextOneIsAResubmission() {
        var submission = buildSubmission(REGISTRATION);

        submission.markAsSubmitted();
        // back to UNSUBMITTED while the partner answers an information request
        submission.markAsUnsubmitted();
        submission.markAsSubmitted();

        assertThat(submission.getSubmissionCount()).isEqualTo(2);
        assertThat(submission.isResubmission()).isTrue();
    }

    @Test
    void legacySubmissionWithTimestampAndZeroCounter_isCountedBeforeResubmission() {
        var submission = buildSubmission(REGISTRATION);
        ReflectionTestUtils.setField(submission, "submittedAt", Instant.parse("2026-12-01T10:00:00Z"));

        assertThat(submission.getSubmissionCount()).isZero();
        assertThat(submission.isResubmission()).isTrue();

        submission.markAsSubmitted();

        assertThat(submission.getSubmissionCount()).isEqualTo(2);
    }

    @Test
    void updateType_changesTypeToProfileChangeVoluntary() {
        var submission = buildSubmission(PROFILE_CHANGE_VOLUNTARY);
        assertThat(submission.getType()).isEqualTo(PROFILE_CHANGE_VOLUNTARY);
    }

    @Test
    void updateForTypeProfileChange_isRegisteredInCommercialRegister_isAssignedAsGiven() {
        // Given a submission of a partner that is registered in the commercial register
        var submission = buildSubmission(PROFILE_CHANGE_VOLUNTARY, true);

        // When the caller hands in the resolved value - the service decides "requested or keep stored",
        // see TrustOnboardingService.resolveIsRegisteredInCommercialRegister
        updateProfileChange(submission, false);

        // Then the submission assigns it, without a rule of its own
        assertThat(submission.getIsRegisteredInCommercialRegister()).isFalse();
    }

    @Test
    void updateForTypeProfileChange_isRegisteredInCommercialRegisterSet_overwritesCurrentValue() {
        // Given a submission of a partner that is not registered
        var submission = buildSubmission(PROFILE_CHANGE_VOLUNTARY, false);

        // When the partner corrects the field, which a profile change may do (EIDARTFE-1301)
        updateProfileChange(submission, true);

        // Then
        assertThat(submission.getIsRegisteredInCommercialRegister()).isTrue();
    }

    private static void updateProfileChange(
        TrustOnboardingSubmission submission,
        Boolean isRegisteredInCommercialRegister
    ) {
        submission.updateForTypeProfileChange(
            Map.of("default", "Entity"),
            new Address(),
            "valid@example.com",
            new Contact("John", "Doe", "john@example.com", "+41 79 123 45 67", Language.DE),
            List.of(new ProofOfPossession("did:example:123", UUID.randomUUID().toString())),
            BusinessPartnerType.BUSINESS,
            SigningRule.SINGLE_SIGNATURE,
            List.of(new Signatory("John", "Doe", "+41 79 123 45 67", "john@example.com")),
            isRegisteredInCommercialRegister
        );
    }

    private static TrustOnboardingSubmission buildSubmission(TrustOnboardingSubmissionType type) {
        return buildSubmission(type, false);
    }

    private static TrustOnboardingSubmission buildSubmission(
        TrustOnboardingSubmissionType type,
        boolean isRegisteredInCommercialRegister
    ) {
        return new TrustOnboardingSubmission(
            type,
            UUID.randomUUID(),
            UUID.randomUUID(),
            Map.of("default", "Entity"),
            new Address(),
            "valid@example.com",
            new Contact("John", "Doe", "john@example.com", "+41 79 123 45 67", Language.DE),
            null,
            isRegisteredInCommercialRegister,
            List.of(new ProofOfPossession("did:example:123", UUID.randomUUID().toString())),
            BusinessPartnerType.BUSINESS,
            SigningRule.SINGLE_SIGNATURE,
            List.of(new Signatory("John", "Doe", "+41 79 123 45 67", "john@example.com"))
        );
    }
}
