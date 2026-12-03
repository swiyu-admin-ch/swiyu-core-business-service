package ch.admin.bj.swiyu.core.business.common.saferpay.client;

import java.net.URI;

/**
 * Connection to our Saferpay account.
 *
 * @param terminalId id of the Saferpay terminal the payments are booked on. A terminal belongs to a
 *                   customer and defines e.g. the accepted payment methods.
 * @param customerId id of our Saferpay account (customer), sent in the header of every request
 * @param baseUrl    root url of the Saferpay JSON API, differs between Saferpay TEST and PROD
 * @param notifyUrl  public url Saferpay calls (GET) once the payment page is done, e.g.
 *                   https://cbs-d.example/api/v1/saferpay/notify. Required, there is no fallback:
 *                   Saferpay sends no data with the callback, so the payment's reference id is
 *                   appended as query parameter, which a static url configured in the Saferpay
 *                   Backoffice could not carry.
 * @param configSet  name of the Payment Page configuration in the Saferpay Backoffice. It defines the
 *                   look (branding) of the payment page. Optional: when empty, Saferpay uses the
 *                   configuration marked as default.
 * @param proxy      outgoing HTTP proxy for the calls to Saferpay, e.g. http://prxp01.admin.ch:8080.
 *                   Saferpay is on the internet, which the stages only reach through this proxy.
 *                   Optional: when empty, Saferpay is called directly (e.g. locally). Only the
 *                   Saferpay client uses it, all internal calls stay direct.
 */
public record SaferpayClientProperties(
    String terminalId,
    String customerId,
    URI baseUrl,
    URI notifyUrl,
    String configSet,
    URI proxy
) {}
