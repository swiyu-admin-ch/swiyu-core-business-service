package ch.admin.bj.swiyu.core.business.modules.trust.infrastructure.web;

import static ch.admin.bj.swiyu.core.business.test.TrustOnboardingSubmissionTestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.admin.bit.jeap.messaging.transactionaloutbox.outbox.TransactionalOutbox;
import ch.admin.bj.swiyu.core.business.common.domain.BusinessPartnerType;
import ch.admin.bj.swiyu.core.business.modules.documents.domain.PartnerDocumentType;
import ch.admin.bj.swiyu.core.business.modules.trust.api.TrustOnboardingSubmissionDto;
import ch.admin.bj.swiyu.core.business.modules.trust.api.TrustOnboardingSubmissionListItemDto;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding.ProofOfPossession;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding.TrustOnboardingSubmission;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding.TrustOnboardingSubmissionStatus;
import ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData;
import ch.admin.bj.swiyu.core.business.test.PartnerDocumentTestData;
import ch.admin.bj.swiyu.core.business.test.RestResponsePage;
import ch.admin.bj.swiyu.core.business.test.TestRepositories;
import ch.admin.bj.swiyu.core.business.test.WithExtendedJeapAuthenticationToken;
import ch.admin.bj.swiyu.core.business.test.container.WithAllTestContainerInitializers;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@WithAllTestContainerInitializers
class TrustOnboardingSubmissionInternalControllerIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TestRepositories testRepositories;

    /** A successful (re)submission writes the audit record and the accepted event to the outbox. */
    @MockitoBean
    private TransactionalOutbox transactionalOutbox;

    @BeforeEach
    void setUp() {
        testRepositories.partnerDocuments.deleteAllInBatch();
        testRepositories.trustOnboardingSubmission.deleteAll();
    }

    @Test
    @WithExtendedJeapAuthenticationToken(
        subject = "deadbeef-0000-0000-0000-000000000000",
        bpRoles = "deadbeef-0000-0000-0000-000000000000 = ti_@trustonboardingsubmission_#read"
    )
    void testGetTrustOnboardings() throws Exception {
        // Arrange
        testRepositories.trustOnboardingSubmission.save(
            trustOnboardingSubmission(
                UUID.fromString("00000000-0000-0000-0000-000000000001"),
                UUID.fromString("deadbeef-0000-0000-0000-000000000000")
            )
        );
        testRepositories.trustOnboardingSubmission.save(
            trustOnboardingSubmission(
                UUID.fromString("00000000-0000-0000-0000-000000000002"),
                UUID.fromString("aaaaaaaa-0000-0000-0000-000000000000")
            )
        );

        // Act
        var onboardings = objectMapper.readValue(
            mockMvc
                .perform(MockMvcRequestBuilders.get("/api/v1/internal/trust/trust-onboarding-submission"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(),
            new TypeReference<RestResponsePage<TrustOnboardingSubmissionListItemDto>>() {}
        );

        // Assert
        assertThat(onboardings.getContent()).hasSize(1);
        assertThat(onboardings.getContent().getFirst().id().toString()).hasToString(
            "00000000-0000-0000-0000-000000000001"
        );
    }

    @Test
    @WithExtendedJeapAuthenticationToken(
        subject = "deadbeef-0000-0000-0000-000000000000",
        userRoles = "ti_@trustonboardingsubmission_#read"
    )
    void testGetTrustOnboardings_WithAccessToAllPartners() throws Exception {
        // Arrange
        testRepositories.trustOnboardingSubmission.save(
            trustOnboardingSubmission(
                UUID.fromString("00000000-0000-0000-0000-000000000001"),
                UUID.fromString("deadbeef-0000-0000-0000-000000000000")
            )
        );
        testRepositories.trustOnboardingSubmission.save(
            trustOnboardingSubmission(
                UUID.fromString("00000000-0000-0000-0000-000000000002"),
                UUID.fromString("aaaaaaaa-0000-0000-0000-000000000000")
            )
        );

        // Act
        var onboardings = objectMapper.readValue(
            mockMvc
                .perform(MockMvcRequestBuilders.get("/api/v1/internal/trust/trust-onboarding-submission"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(),
            new TypeReference<RestResponsePage<TrustOnboardingSubmissionListItemDto>>() {}
        );

        // Assert
        assertThat(onboardings.getContent()).hasSize(2);
    }

    @Test
    @WithExtendedJeapAuthenticationToken(
        subject = "deadbeef-0000-0000-0000-000000000000",
        bpRoles = "deadbeef-0000-0000-0000-000000000000 = ti_@trustonboardingsubmission_#read"
    )
    void testGetTrustOnboardingSubmission() throws Exception {
        // Arrange
        var submission = testRepositories.trustOnboardingSubmission.save(trustOnboardingSubmission());

        // Act
        mockMvc
            .perform(
                MockMvcRequestBuilders.get(
                    "/api/v1/internal/trust/trust-onboarding-submission/{id}",
                    submission.getId()
                )
            )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.resubmission").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.timedOut").doesNotHaveJsonPath());
    }

    @Test
    @WithExtendedJeapAuthenticationToken(
        subject = "deadbeef-0000-0000-0000-000000000000",
        bpRoles = "deadbeef-0000-0000-0000-000000000000 = ti_@trustonboardingsubmission_#write"
    )
    void testUpdateTrustOnboardingSubmission() throws Exception {
        // Arrange
        // The update confirms the partner type, so the submission's partner has to exist and be governmental - the type
        // the update asks for. Another test class may have left its own version of the seeded partner behind.
        var partner = testRepositories.businessPartner
            .findById(BusinessEntityTestData.ENTITY_A)
            .orElseGet(() -> testRepositories.businessPartner.save(BusinessEntityTestData.businessPartnerA()));
        partner.changeType(BusinessPartnerType.GOVERNMENTAL_INSTITUTION);
        testRepositories.businessPartner.saveAndFlush(partner);
        var testSubmission = trustOnboardingSubmission();
        TrustOnboardingSubmission submission = testRepositories.trustOnboardingSubmission.save(testSubmission);
        var trustOnboardingSubmissionId = submission.getId();
        var updateDto = trustOnboardingSubmissionRequestDtoUpdate();

        // Act
        MvcResult result = mockMvc
            .perform(
                MockMvcRequestBuilders.put(
                    "/api/v1/internal/trust/trust-onboarding-submission/{id}",
                    trustOnboardingSubmissionId
                )
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(asJsonString(updateDto))
            )
            .andReturn();

        // Assert
        assertThat(result.getResponse().getStatus()).isEqualTo(HttpStatus.OK.value());
        var trustOnboardingSubmissionDto = toTrustOnboardingSubmissionDto(result.getResponse().getContentAsString());
        assertThat(trustOnboardingSubmissionDto.entityEmail()).isEqualTo(updateDto.getEntityEmail());
    }

    @Test
    @WithExtendedJeapAuthenticationToken(
        subject = "deadbeef-0000-0000-0000-000000000000",
        bpRoles = "deadbeef-0000-0000-0000-000000000000 = ti_@trustonboardingsubmission_#write"
    )
    void testCreateTrustOnboardingSubmission() throws Exception {
        // Arrange
        var requestDto = trustOnboardingSubmissionRequestDto();

        // Act
        MvcResult response = mockMvc
            .perform(
                MockMvcRequestBuilders.post("/api/v1/internal/trust/trust-onboarding-submission")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(asJsonString(requestDto))
            )
            .andReturn();

        // Assert
        // Add assertions to verify the response content
        assertThat(response.getResponse().getStatus()).isEqualTo(HttpStatus.OK.value());
        var trustOnboardingSubmissionDto = toTrustOnboardingSubmissionDto(response.getResponse().getContentAsString());
        assertThat(trustOnboardingSubmissionDto).isNotNull();
    }

    @Test
    @WithExtendedJeapAuthenticationToken(
        subject = "deadbeef-0000-0000-0000-000000000000",
        bpRoles = "deadbeef-0000-0000-0000-000000000000 = ti_@trustonboardingsubmission_#write"
    )
    void testCreateTrustOnboardingSubmission_invalidContactPhone_returnsBadRequest() throws Exception {
        var requestDto = trustOnboardingSubmissionRequestDto();
        var requestBody = (ObjectNode) objectMapper.readTree(asJsonString(requestDto));
        ((ObjectNode) requestBody.get("contactPerson")).put("phone", "0791234567");
        var invalidRequestBody = objectMapper.writeValueAsString(requestBody);

        mockMvc
            .perform(
                MockMvcRequestBuilders.post("/api/v1/internal/trust/trust-onboarding-submission")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(invalidRequestBody)
            )
            .andExpect(status().isBadRequest());
    }

    @Test
    @WithExtendedJeapAuthenticationToken(
        subject = "deadbeef-0000-0000-0000-000000000000",
        bpRoles = "deadbeef-0000-0000-0000-000000000000 = ti_@trustonboardingsubmission_#write"
    )
    void resubmit_afterAnInformationRequest_returnsOk() throws Exception {
        // GIVEN
        var submission = saveSubmittableSubmissionOfActivePartnerA(true);

        // WHEN
        mockMvc.perform(resubmitRequest(submission)).andExpect(status().isOk());

        // THEN
        var resubmitted = testRepositories.trustOnboardingSubmission.findById(submission.getId()).orElseThrow();
        assertThat(resubmitted.getSubmissionCount()).isEqualTo(2);
    }

    @Test
    @WithExtendedJeapAuthenticationToken(
        subject = "deadbeef-0000-0000-0000-000000000000",
        bpRoles = "deadbeef-0000-0000-0000-000000000000 = ti_@trustonboardingsubmission_#write"
    )
    void resubmit_ofANeverSubmittedSubmission_returnsBadRequestWithItsOwnCode() throws Exception {
        // GIVEN
        var submission = saveSubmittableSubmissionOfActivePartnerA(false);

        // WHEN / THEN
        mockMvc
            .perform(resubmitRequest(submission))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errorCode").value("submission_not_a_resubmission"));
    }

    @Test
    @WithExtendedJeapAuthenticationToken(
        subject = "aaaaaaaa-0000-0000-0000-000000000000",
        bpRoles = "aaaaaaaa-0000-0000-0000-000000000000 = ti_@trustonboardingsubmission_#write"
    )
    void resubmit_ofAnotherPartnersSubmission_isForbidden() throws Exception {
        // GIVEN
        var submission = saveSubmittableSubmissionOfActivePartnerA(true);

        // WHEN / THEN
        mockMvc.perform(resubmitRequest(submission)).andExpect(status().isForbidden());
    }

    private static MockHttpServletRequestBuilder resubmitRequest(TrustOnboardingSubmission submission) {
        return MockMvcRequestBuilders.post(
            "/api/v1/internal/trust/trust-onboarding-submission/{id}/resubmit",
            submission.getId()
        )
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"version\": " + submission.getVersion() + "}");
    }

    /** A complete submission of the active partner A; submitted before means an information request was answered. */
    private TrustOnboardingSubmission saveSubmittableSubmissionOfActivePartnerA(boolean submittedBefore) {
        var partner = testRepositories.businessPartner
            .findById(BusinessEntityTestData.ENTITY_A)
            .orElseGet(() -> testRepositories.businessPartner.save(BusinessEntityTestData.businessPartnerA()));
        partner.changeType(BusinessPartnerType.BUSINESS);
        partner.markAsProvisioned();
        testRepositories.businessPartner.saveAndFlush(partner);
        var submission = testRepositories.trustOnboardingSubmission.saveAndFlush(
            trustOnboardingSubmission(
                UUID.randomUUID(),
                BusinessEntityTestData.ENTITY_A,
                TrustOnboardingSubmissionStatus.UNSUBMITTED
            )
        );
        var document = testRepositories.partnerDocuments.saveAndFlush(
            PartnerDocumentTestData.partnerDocumemt(
                BusinessEntityTestData.ENTITY_A,
                PartnerDocumentType.TRUST_ONBOARDING_DECLARATION_OF_INTENT,
                submission.getId()
            )
        );
        submission.updateDeclarationOfIntent(declarationOfIntent(document.getId()));
        submission.submitProofOfPossessions(
            submission.getProofOfPossessions().stream().map(ProofOfPossession::toValid).toList()
        );
        if (submittedBefore) {
            submission.markAsSubmitted();
            submission.markAsUnsubmitted();
        }
        return testRepositories.trustOnboardingSubmission.saveAndFlush(submission);
    }

    private String asJsonString(Object object) throws JacksonException {
        return new JsonMapper().writeValueAsString(object);
    }

    private TrustOnboardingSubmissionDto toTrustOnboardingSubmissionDto(String responseString) throws JacksonException {
        return objectMapper.readValue(responseString, TrustOnboardingSubmissionDto.class);
    }
}
