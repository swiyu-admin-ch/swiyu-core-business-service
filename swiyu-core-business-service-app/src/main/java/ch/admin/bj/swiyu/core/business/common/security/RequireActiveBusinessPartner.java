package ch.admin.bj.swiyu.core.business.common.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Refuses the endpoint with {@code 403 PARTNER_NOT_PROVISIONED} while the business partner is not provisioned. Accepts a SpEL
 * expression for a partner id in method arguments or request bodies. Endpoints that resolve the partner from a resource call
 * {@link RequireActiveBusinessPartnerValidator#validateIsActive} directly.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireActiveBusinessPartner {
    /** SpEL expression resolving to a UUID, e.g. {@code #partnerId} or {@code #submission.partnerId()}. */
    String value();
}
