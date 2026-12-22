package ch.admin.bj.swiyu.core.business.modules.payment.api;

/** A generated payment receipt with the file name it is delivered under. */
public record PaymentReceiptPdfDto(String fileName, byte[] content) {}
