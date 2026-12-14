package ch.admin.bj.swiyu.core.business.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import ch.admin.bj.swiyu.core.business.common.exceptions.PartnerNotProvisionedException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;

class RequireActiveBusinessPartnerAspectTest {

    private final RequireActiveBusinessPartnerValidator validator = mock(RequireActiveBusinessPartnerValidator.class);

    private GuardedEndpoint endpoint() {
        var factory = new AspectJProxyFactory(new GuardedEndpoint());
        factory.addAspect(new RequireActiveBusinessPartnerAspect(validator));
        return factory.getProxy();
    }

    @Test
    void namedPathParameter_resolvesUuid() {
        var partnerId = UUID.randomUUID();
        endpoint().path(partnerId);
        verify(validator).validateIsActive(partnerId);
    }

    @Test
    void requestBodyAccessor_resolvesUuid() {
        var partnerId = UUID.randomUUID();
        endpoint().body(new Submission(partnerId));
        verify(validator).validateIsActive(partnerId);
    }

    @Test
    void positionalParameter_convertsStringUuid() {
        var partnerId = UUID.randomUUID();
        endpoint().positional(partnerId.toString());
        verify(validator).validateIsActive(partnerId);
    }

    @Test
    void missingPartnerId_doesNotRunEndpoint() {
        var target = endpoint();
        assertThatThrownBy(() -> target.path(null)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(validator);
        assertThat(target.invocationCount()).isZero();
    }

    @Test
    void inactivePartner_doesNotRunEndpoint() {
        var partnerId = UUID.randomUUID();
        var target = endpoint();
        doThrow(new PartnerNotProvisionedException("Not provisioned")).when(validator).validateIsActive(partnerId);
        assertThatThrownBy(() -> target.path(partnerId)).isInstanceOf(PartnerNotProvisionedException.class);
        assertThat(target.invocationCount()).isZero();
    }

    public record Submission(UUID partnerId) {}

    static class GuardedEndpoint {

        private int invocations;

        public int invocationCount() {
            return invocations;
        }

        @RequireActiveBusinessPartner("#partnerId")
        public void path(UUID partnerId) {
            invocations++;
        }

        @RequireActiveBusinessPartner("#submission.partnerId()")
        public void body(Submission submission) {
            invocations++;
        }

        @RequireActiveBusinessPartner("#p0")
        public void positional(String partnerId) {
            invocations++;
        }
    }
}
