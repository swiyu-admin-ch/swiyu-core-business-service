package ch.admin.bj.swiyu.core.business.common.api;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(
    name = "ApiErrorCode",
    enumAsRef = true,
    description = """
           | Value                                       | Description                                                                           |
           | ------------------------------------------- | ------------------------------------------------------------------------------------- |
           | data_invalid                                | Indicates that the given data was invalid in syntax or semantic.                      |
           | data_invalid_virus_detected                 | Indicates that the given data contains a virus.                                       |
           | resource_not_found                          | Indicates that the requested data was not found in the given context.                 |
           | resource_forbidden                          | Indicates that the requested data is not available with the permissions used.         |
           | action_forbidden                            | Indicates that the requested action could not be processed with the permissions used. |
           | partner_is_not_governmental                 | Indicates that the partner is not governmental.                                       |
           | partner_is_not_trusted                      | Indicates that the partner is not trusted.                                            |
           | partner_not_provisioned                     | Indicates that the partner is not provisioned yet and may only register and pay.      |
           | partner_suspended                           | Indicates that the partner is suspended.                                              |
           | business_data_integrity_violation           | Indicates that a business data integrity violation occurred.                          |
           | crypto_integrity_validation_failed          | Indicates that the crypto integrity validation failed.                                |
           | did_resolve_failed                          | Indicates that the DID resolution failed.                                             |
           | document_not_found                          | Indicates that the document was not found.                                            |
           | identifier_validation_failed                | Indicates that the identifier validation failed.                                      |
           | invalid_pagination                          | Indicates that the pagination parameters are invalid.                                 |
           | max_size_exceeded                           | Indicates that the maximum size was exceeded.                                         |
           | object_count_limit_reached                  | Indicates that the object count limit was reached.                                    |
           | payment_disabled                            | Indicates that the payment feature is currently disabled.                             |
           | payment_receipt_not_available               | Indicates that the payment receipt is not available for the given payment.            |
           | payment_return_url_not_allowed              | Indicates that the given return URL is not in the configured allowed origins.         |
           | status_list_validation_failed               | Indicates that the status list validation failed.                                     |
           | submission_not_a_resubmission               | Indicates that a submission that was never submitted cannot be resubmitted.           |
           | trust_onboarding_document_validation_failed | Indicates that the trust onboarding document validation failed.                       |
           | vc_schema_submission_not_found              | Indicates that the VC schema submission was not found.                                |
           | vc_type_metadata_validation_failed          | Indicates that the VC type metadata validation failed.                                |
           | delete_failed                               | Indicates that a delete action did fail.                                              |
    """
)
public enum ApiErrorCodeDto {
    DATA_INVALID("data_invalid"),
    DATA_INVALID_VIRUS_DETECTED("data_invalid_virus_detected"),
    RESOURCE_NOT_FOUND("resource_not_found"),
    RESOURCE_FORBIDDEN("resource_forbidden"),
    ACTION_FORBIDDEN("action_forbidden"),
    PARTNER_IS_NOT_GOVERNMENTAL("partner_is_not_governmental"),
    PARTNER_IS_NOT_TRUSTED("partner_is_not_trusted"),
    PARTNER_NOT_PROVISIONED("partner_not_provisioned"),
    PARTNER_SUSPENDED("partner_suspended"),
    BUSINESS_DATA_INTEGRITY_VIOLATION("business_data_integrity_violation"),
    CRYPTO_INTEGRITY_VALIDATION_FAILED("crypto_integrity_validation_failed"),
    DID_RESOLVE_FAILED("did_resolve_failed"),
    DOCUMENT_NOT_FOUND("document_not_found"),
    IDENTIFIER_VALIDATION_FAILED("identifier_validation_failed"),
    INVALID_PAGINATION("invalid_pagination"),
    MAX_SIZE_EXCEEDED("max_size_exceeded"),
    OBJECT_COUNT_LIMIT_REACHED("object_count_limit_reached"),
    PAYMENT_ALREADY_PENDING("payment_already_pending"),
    PAYMENT_DISABLED("payment_disabled"),
    PAYMENT_RECEIPT_NOT_AVAILABLE("payment_receipt_not_available"),
    PAYMENT_RETURN_URL_NOT_ALLOWED("payment_return_url_not_allowed"),
    PRODUCT_NOT_AVAILABLE("product_not_available"),
    STATUS_LIST_VALIDATION_FAILED("status_list_validation_failed"),
    SUBMISSION_NOT_A_RESUBMISSION("submission_not_a_resubmission"),
    TRUST_ONBOARDING_DOCUMENT_VALIDATION_FAILED("trust_onboarding_document_validation_failed"),
    VC_SCHEMA_SUBMISSION_NOT_FOUND("vc_schema_submission_not_found"),
    VC_TYPE_METADATA_VALIDATION_FAILED("vc_type_metadata_validation_failed"),
    VQPS_PUBLICATION_FAILED("vqps_publication_failed"),
    VQPS_PUBLICATION_WAIT_TIMEOUT("vqps_publication_wait_timeout"),
    DELETE_FAILED("delete_failed");

    // Keep lowercase values for backwards compatibility.
    private final String code;

    @JsonCreator
    ApiErrorCodeDto(String code) {
        this.code = code;
    }

    @JsonValue
    @Override
    public String toString() {
        return code;
    }
}
