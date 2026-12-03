package ch.admin.bj.swiyu.core.business.common.saferpay.client;

import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.*;

public interface SaferpayClient {
    SaferpayInitializeResult initialize(SaferpayInitializePaymentCommand command);

    SaferpayAssertResult assertPayment(SaferpayAssertCommand command);

    SaferpayCaptureResult captureTransaction(SaferpayCaptureCommand command);

    SaferpayCancelResult cancelTransaction(SaferpayCancelCommand command);
}
