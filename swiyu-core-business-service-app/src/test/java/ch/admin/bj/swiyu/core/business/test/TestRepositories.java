package ch.admin.bj.swiyu.core.business.test;

import ch.admin.bj.swiyu.core.business.modules.documents.domain.PartnerDocumentsRepository;
import ch.admin.bj.swiyu.core.business.modules.identifier.domain.IdentifierEntryRepository;
import ch.admin.bj.swiyu.core.business.modules.management.domain.BusinessPartnerIdentityRepository;
import ch.admin.bj.swiyu.core.business.modules.management.domain.BusinessPartnerRepository;
import ch.admin.bj.swiyu.core.business.modules.order.domain.OrderRepository;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.PaymentRepository;
import ch.admin.bj.swiyu.core.business.modules.status.domain.StatusListEntryRepository;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding.TrustAdditionalDidsSubmissionRepository;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding.TrustOnboardingSubmissionRepository;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.protectedverification.ProtectedVerificationSubmissionRepository;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.vcschema.VcSchemaSubmissionRepository;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.vqps.VqpsSubmissionRepository;
import lombok.AllArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.test.context.transaction.TestTransaction;

/**
 * Convenience class for Integration Tests for the following reasons:
 *
 * <ul>
 *     <li>Simple access for cleaning data in between tests and commiting transactions</li>
 *     <li>Simple access to a repo (inject only this one)</li>
 * </ul>
 */
@Component
@AllArgsConstructor
public class TestRepositories {

    public final IdentifierEntryRepository identifierEntry;
    public final BusinessPartnerRepository businessPartner;
    public final BusinessPartnerIdentityRepository businessPartnerIdentity;
    public final VcSchemaSubmissionRepository vcSchemaSubmission;
    public final TrustOnboardingSubmissionRepository trustOnboardingSubmission;
    public final VqpsSubmissionRepository vqpsSubmission;
    public final TrustAdditionalDidsSubmissionRepository trustAdditionalDidsSubmission;
    public final PartnerDocumentsRepository partnerDocuments;
    public final StatusListEntryRepository statusListEntry;
    public final ProtectedVerificationSubmissionRepository protectedVerificationSubmission;
    public final PaymentRepository payment;
    public final OrderRepository order;

    /**
     * Truncates all tables.
     */
    public void truncateTables() {
        var activeTransaction = TestTransaction.isActive();
        if (activeTransaction) {
            // first commit, since in spring each test starts with an open transaction
            commit();
        }
        // now each delete in separate transaction
        // payments reference their order, both reference the business partner
        payment.deleteAllInBatch();
        order.deleteAllInBatch();
        partnerDocuments.deleteAllInBatch();
        // status list entries reference their issuer identifier entry
        statusListEntry.deleteAllInBatch();
        identifierEntry.deleteAllInBatch();
        businessPartnerIdentity.deleteAllInBatch();
        businessPartner.deleteAllInBatch();
        vcSchemaSubmission.deleteAllInBatch();
        trustOnboardingSubmission.deleteAllInBatch();
        trustAdditionalDidsSubmission.deleteAllInBatch();
        vqpsSubmission.deleteAllInBatch();
        protectedVerificationSubmission.deleteAllInBatch();
        if (activeTransaction) {
            // so all tests start with an open transaction
            startNewTransaction();
        }
    }

    /**
     * Opens a new Transaction. Might be useful if there are multiple transactions are needed within a test.
     */
    public void startNewTransaction() {
        TestTransaction.start();
    }

    public void commit() {
        TestTransaction.flagForCommit();
        TestTransaction.end();
    }
}
