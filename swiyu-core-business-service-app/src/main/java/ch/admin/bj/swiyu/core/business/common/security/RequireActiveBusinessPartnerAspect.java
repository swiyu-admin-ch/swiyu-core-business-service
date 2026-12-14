package ch.admin.bj.swiyu.core.business.common.security;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.stereotype.Component;

/**
 * Applies {@link RequireActiveBusinessPartner}. Lowest precedence, so it runs after {@code @PreAuthorize}: a caller
 * without the role gets {@code RESOURCE_FORBIDDEN} and learns nothing about the partner.
 */
@Aspect
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
@RequiredArgsConstructor
public class RequireActiveBusinessPartnerAspect {

    private static final SpelExpressionParser EXPRESSION_PARSER = new SpelExpressionParser();
    private static final DefaultParameterNameDiscoverer PARAMETER_NAMES = new DefaultParameterNameDiscoverer();

    private final RequireActiveBusinessPartnerValidator validator;

    @Before("@annotation(requireActive)")
    public void validateIsActive(JoinPoint joinPoint, RequireActiveBusinessPartner requireActive) {
        var signature = (MethodSignature) joinPoint.getSignature();
        var method = AopUtils.getMostSpecificMethod(signature.getMethod(), joinPoint.getTarget().getClass());
        var context = new MethodBasedEvaluationContext(
            joinPoint.getTarget(),
            method,
            joinPoint.getArgs(),
            PARAMETER_NAMES
        );
        var partnerId = EXPRESSION_PARSER.parseExpression(requireActive.value()).getValue(context, UUID.class);
        if (partnerId == null) {
            throw new IllegalStateException(
                "@RequireActiveBusinessPartner must resolve to a business partner id: " + method
            );
        }
        validator.validateIsActive(partnerId);
    }
}
