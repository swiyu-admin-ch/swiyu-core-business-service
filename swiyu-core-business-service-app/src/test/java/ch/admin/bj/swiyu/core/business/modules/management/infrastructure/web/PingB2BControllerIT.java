/*
 * SPDX-FileCopyrightText: 2026 Swiss Confederation
 *
 * SPDX-License-Identifier: MIT
 */

package ch.admin.bj.swiyu.core.business.modules.management.infrastructure.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.admin.bit.jeap.security.test.resource.configuration.PermitAllWebSecurityConfiguration;
import ch.admin.bj.swiyu.core.business.common.audit.AuditPublisher;
import ch.admin.bj.swiyu.core.business.test.container.WithAllTestContainerInitializers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The jEAP security test starter registers a permit-all filter chain that would hide a missing
 * public rule for {@code /ping}. Excluding it makes this test verify the production security setup.
 */
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@ImportAutoConfiguration(exclude = PermitAllWebSecurityConfiguration.class)
@WithAllTestContainerInitializers
@MockitoBean(types = AuditPublisher.class)
class PingB2BControllerIT {

    private static final String PING_URL = "/ping";

    @Autowired
    protected MockMvc mvc;

    @Test
    void testPing_isReachableWithoutAuthentication() throws Exception {
        mvc.perform(get(PING_URL)).andExpect(status().isOk()).andExpect(content().string(""));
    }
}
