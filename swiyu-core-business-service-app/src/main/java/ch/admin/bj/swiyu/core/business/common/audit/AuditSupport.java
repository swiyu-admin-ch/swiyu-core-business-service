package ch.admin.bj.swiyu.core.business.common.audit;

import ch.admin.bit.jeap.security.resource.token.JeapAuthenticationToken;
import ch.admin.bj.swiyu.core.business.common.security.SystemUserAuthentication;
import java.util.Objects;
import lombok.AllArgsConstructor;
import org.springframework.context.ApplicationContext;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@AllArgsConstructor
@Component
public class AuditSupport {

    private final ApplicationContext applicationContext;

    public AuditTrigger getCurrentAuditTrigger() {
        var token = SecurityContextHolder.getContext().getAuthentication();

        return switch (token) {
            case JeapAuthenticationToken userToken -> {
                String userId;
                String idp;
                try {
                    userId = Objects.requireNonNull(userToken).getTokenSubject();
                    idp = Objects.requireNonNull(userToken.getToken().getIssuer()).toString();
                } catch (NullPointerException e) {
                    throw new AuthorizationDeniedException("User authorization is missing details.");
                }
                yield new AuditTrigger.User(userId, idp);
            }
            case SystemUserAuthentication systemUser -> new AuditTrigger.SystemComponent(
                "BJ",
                applicationContext.getApplicationName(),
                systemUser.getName()
            );
            case null, default -> throw new AuthorizationDeniedException("Authorization could not be detected.");
        };
    }
}
