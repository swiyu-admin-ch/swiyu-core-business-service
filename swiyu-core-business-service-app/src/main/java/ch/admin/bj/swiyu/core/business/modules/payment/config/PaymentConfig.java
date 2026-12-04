package ch.admin.bj.swiyu.core.business.modules.payment.config;

import ch.admin.bj.swiyu.core.business.common.config.FunctionalityProperties;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.DefaultSaferpayClient;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.MockSaferpayClient;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.SaferpayClient;
import ch.admin.bj.swiyu.saferpay.client.invoker.ApiClient;
import jakarta.annotation.PostConstruct;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.boot.http.client.JdkClientHttpRequestFactoryBuilder;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.ReloadableResourceBundleMessageSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

/**
 * Checks the payment configuration at startup, but only when the payment feature is enabled. This way a
 * stage that does not offer payments yet can start without any payment values, while a stage with the
 * feature enabled still fails fast on a missing value.
 */
@Configuration
@RequiredArgsConstructor
public class PaymentConfig {

    private static final String SAFERPAY_CLIENT_SSL_BUNDLE = "saferpay";

    public static final String TEMPLATE_PREFIX = "templates/pdf/";
    public static final String TEMPLATE_SUFFIX = ".html";

    private final FunctionalityProperties functionalityProperties;
    private final PaymentProperties paymentProperties;

    @PostConstruct
    public void validateWhenPaymentEnabled() {
        if (!Boolean.TRUE.equals(functionalityProperties.paymentEnabled())) {
            return;
        }
        var missing = new ArrayList<String>();
        if (paymentProperties.allowedReturnOrigins().isEmpty()) {
            missing.add("payment.allowed-return-origins");
        }
        if (!StringUtils.hasText(paymentProperties.saferpay().terminalId())) {
            missing.add("payment.saferpay.terminal-id");
        }
        if (!StringUtils.hasText(paymentProperties.saferpay().customerId())) {
            missing.add("payment.saferpay.customer-id");
        }
        var baseUrl = paymentProperties.saferpay().baseUrl();
        if (baseUrl == null || !StringUtils.hasText(baseUrl.toString())) {
            missing.add("payment.saferpay.base-url");
        }
        var notifyUrl = paymentProperties.saferpay().notifyUrl();
        if (notifyUrl == null || !StringUtils.hasText(notifyUrl.toString())) {
            missing.add("payment.saferpay.notify-url");
        } else if (!"http".equals(notifyUrl.getScheme()) && !"https".equals(notifyUrl.getScheme())) {
            // Saferpay only accepts http and https for the notification url
            throw new IllegalStateException(
                "payment.saferpay.notify-url must be an http(s) url, but was: " + notifyUrl
            );
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException(
                "The payment feature is enabled, but these properties are not set: " + String.join(", ", missing)
            );
        }
    }

    /**
     * MessageSource for receipt translations.
     * Loads properties from classpath:templates/pdf/receipt*.properties
     */
    @Bean
    public MessageSource receiptMessageSource() {
        var messageSource = new ReloadableResourceBundleMessageSource();
        messageSource.setBasename("classpath:templates/pdf/receipt");
        messageSource.setDefaultEncoding(StandardCharsets.UTF_8.name());
        messageSource.setCacheSeconds(3600);
        messageSource.setFallbackToSystemLocale(false);
        return messageSource;
    }

    /** Only needed by DefaultSaferpayClient, so not created when the Saferpay mock is used. */
    @Bean
    @ConditionalOnProperty(name = "saferpay.mock", havingValue = "false", matchIfMissing = true)
    public RestClient saferpayRestClient(
        RestClient.Builder restClientBuilder,
        HttpClientSettings httpClientSettings,
        SslBundles sslBundles
    ) {
        var saferpay = paymentProperties.saferpay();
        // Like RestClientSsl.fromBundle: the timeouts of spring.http.clients plus the client certificate of
        // the "saferpay" bundle. Built by hand only to add the proxy, which fromBundle cannot do. Uses the
        // JDK HttpClient explicitly (proxy via ProxySelector), so spring.http.clients.imperative.factory and
        // ClientHttpRequestFactoryCustomizer beans do not apply to this client.
        var settings = httpClientSettings.withSslBundle(sslBundles.getBundle(SAFERPAY_CLIENT_SSL_BUNDLE));
        restClientBuilder.requestFactory(requestFactoryBuilder(saferpay.proxy()).build(settings));
        // the base url may be missing as long as the payment feature is disabled, see PaymentConfig
        if (saferpay.baseUrl() != null) {
            restClientBuilder.baseUrl(saferpay.baseUrl().toString());
        }
        return restClientBuilder.build();
    }

    /**
     * Invoker of the generated Saferpay client. The generated code builds absolute request URLs from
     * its own base path, so the configured base url has to be set here as well (without a trailing
     * slash). When the payment feature is disabled the base url may be empty; the client is still
     * created so that the application can start, but it must not be used.
     */
    @Bean
    @ConditionalOnProperty(name = "saferpay.mock", havingValue = "false", matchIfMissing = true)
    public ApiClient saferpayApiClient(
        @Qualifier("saferpayRestClient") RestClient saferpayRestClient,
        PaymentProperties paymentProperties
    ) {
        var apiClient = new ApiClient(saferpayRestClient);
        var baseUrl = paymentProperties.saferpay().baseUrl();
        if (baseUrl != null && StringUtils.hasText(baseUrl.toString())) {
            apiClient.setBasePath(StringUtils.trimTrailingCharacter(baseUrl.toString(), '/'));
        }
        return apiClient;
    }

    @Bean
    @ConditionalOnProperty(name = "saferpay.mock", havingValue = "false", matchIfMissing = true)
    public SaferpayClient saferpayClient(ApiClient saferpayApiClient, PaymentProperties paymentProperties) {
        return new DefaultSaferpayClient(saferpayApiClient, paymentProperties.saferpay());
    }

    @Bean
    @ConditionalOnProperty(name = "saferpay.mock", havingValue = "true")
    public SaferpayClient mockSaferpayClient() {
        return new MockSaferpayClient();
    }

    /**
     * Template engine for payment receipt PDF generation. Separate from the email template engine to allow
     * different template locations and configuration.
     *
     * <p>Uses {@link TemplateMode#HTML} since the templates are HTML documents that will be converted to PDF via
     * Flying-Saucer. HTML mode escapes every resolved variable, which is why the templates use
     * {@code [[${...}]]} and {@code th:text} and never the unescaped {@code [(${...})]} form.
     */
    @Bean
    public TemplateEngine receiptTemplateEngine() {
        var resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix(TEMPLATE_PREFIX);
        resolver.setSuffix(TEMPLATE_SUFFIX);
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding(StandardCharsets.UTF_8.name());
        resolver.setCacheable(true);

        var engine = new TemplateEngine();
        engine.setTemplateResolver(resolver);
        return engine;
    }

    @Bean("transactionTemplateRequiresNew")
    @ConditionalOnProperty(name = "app.functionality.payment-enabled", havingValue = "true", matchIfMissing = false)
    public TransactionTemplate transactionTemplateRequiresNew(PlatformTransactionManager transactionManager) {
        var template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return template;
    }

    /**
     * The HTTP client for Saferpay, sending every request through {@code proxy} if one is configured.
     * The proxy is set explicitly with a {@link ProxySelector} and only on this client: the internal
     * calls of the service stay direct.
     */
    private static JdkClientHttpRequestFactoryBuilder requestFactoryBuilder(URI proxy) {
        var builder = ClientHttpRequestFactoryBuilder.jdk();
        if (proxy == null || proxy.toString().isBlank()) {
            return builder;
        }
        // e.g. "prxp01.admin.ch:8080" without scheme would parse without host and silently go direct
        if (proxy.getHost() == null || proxy.getPort() < 0) {
            throw new IllegalStateException(
                "payment.saferpay.proxy '%s' needs scheme, host and port, e.g. http://prxp01.admin.ch:8080".formatted(
                    proxy
                )
            );
        }
        return builder.withProxySelector(ProxySelector.of(new InetSocketAddress(proxy.getHost(), proxy.getPort())));
    }
}
