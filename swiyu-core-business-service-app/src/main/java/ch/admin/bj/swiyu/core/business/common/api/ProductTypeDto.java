package ch.admin.bj.swiyu.core.business.common.api;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(name = "ProductType")
public enum ProductTypeDto {
    BASE_REGISTRATION,
    ADDITIONAL_DID,
    TRUST_REGISTRATION,
}
