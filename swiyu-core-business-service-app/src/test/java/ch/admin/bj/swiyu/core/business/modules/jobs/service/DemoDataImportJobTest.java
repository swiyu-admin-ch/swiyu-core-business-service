package ch.admin.bj.swiyu.core.business.modules.jobs.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import ch.admin.bj.swiyu.core.business.common.security.SystemUserAuthentication;
import ch.admin.bj.swiyu.core.business.modules.dataimport.service.DemoDataImportService;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

class DemoDataImportJobTest {

    private final DemoDataImportService demoDataImportService = mock(DemoDataImportService.class);
    private final DemoDataImportJob job = new DemoDataImportJob(demoDataImportService);
    private final Authentication previousAuthentication = new TestingAuthenticationToken("tester", "credentials");

    @BeforeEach
    void setUp() {
        SecurityContextHolder.getContext().setAuthentication(previousAuthentication);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void importsTheDemoDataAsSystemUser() {
        var authenticationDuringRun = new AtomicReference<Authentication>();
        doAnswer(invocation -> {
            authenticationDuringRun.set(SecurityContextHolder.getContext().getAuthentication());
            return null;
        })
            .when(demoDataImportService)
            .generateBusinessPartners();

        job.importDemoData();

        assertThat(authenticationDuringRun.get()).isInstanceOf(SystemUserAuthentication.class);
        verify(demoDataImportService).generateBusinessPartners();
        verify(demoDataImportService).syncBusinessPartnersToPams();
        verify(demoDataImportService).generateBusinessPartnerIdentities();
        verify(demoDataImportService).generateIdentifierEntries();
        verify(demoDataImportService).deleteDemoTrustOnboardingSubmissions();
        verify(demoDataImportService).generateTrustOnboardingSubmissions();
        verify(demoDataImportService).deleteDemoProtectedVerificationSubmissions();
        verify(demoDataImportService).generateProtectedVerificationSubmissions();
        verify(demoDataImportService).generateOrdersAndPayments();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isSameAs(previousAuthentication);
    }

    @Test
    void restoresThePreviousAuthenticationWhenTheImportFails() {
        doThrow(new IllegalStateException("import failed")).when(demoDataImportService).generateOrdersAndPayments();

        job.importDemoData();

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isSameAs(previousAuthentication);
    }
}
