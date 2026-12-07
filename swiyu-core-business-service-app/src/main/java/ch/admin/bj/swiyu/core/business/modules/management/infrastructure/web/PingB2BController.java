/*
 * SPDX-FileCopyrightText: 2026 Swiss Confederation
 *
 * SPDX-License-Identifier: MIT
 */

package ch.admin.bj.swiyu.core.business.modules.management.infrastructure.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AllArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Unauthenticated liveness endpoint for the external health monitoring.
 * <p>
 * The API Gateway publishes it on the B2B identifier domain, so the monitoring can reach it without a
 * token. It only answers with HTTP 200 and an empty body and is documented as IF-009.005 in the B2B
 * OpenAPI groups. See {@code WebSecurityConfig#pingFilterChain} for the matching public security rule.
 * </p>
 */
@RestController
@AllArgsConstructor
@Tag(name = "Ping B2B Controller", description = "Answers with HTTP 200")
public class PingB2BController {

    @GetMapping("/ping")
    @Operation(summary = "IF-009.005 - Respond with HTTP 200")
    @ApiResponse(responseCode = "200", description = "Success")
    public ResponseEntity<Void> ping() {
        return ResponseEntity.ok().build();
    }
}
