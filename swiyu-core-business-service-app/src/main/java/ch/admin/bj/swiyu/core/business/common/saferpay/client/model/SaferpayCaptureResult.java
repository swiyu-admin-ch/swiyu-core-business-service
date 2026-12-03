package ch.admin.bj.swiyu.core.business.common.saferpay.client.model;

import java.time.Instant;

public record SaferpayCaptureResult(String transactionId, String status, Instant date) {}
