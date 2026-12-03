package ch.admin.bj.swiyu.core.business.common.saferpay.client.model;

import java.time.Instant;

public record SaferpayCancelResult(String transactionId, Instant date, String orderId) {}
