package ch.admin.bj.swiyu.core.business.modules.status.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class StatusListEntryTest {

    @Test
    void recordInitialUpload_setsIssuerAndIssuedAt() {
        // GIVEN
        var entry = new StatusListEntry(UUID.randomUUID(), UUID.randomUUID());
        var issuedAt = Instant.parse("2026-01-01T00:00:00Z");
        var issuerIdentifierEntryId = UUID.randomUUID();

        // WHEN
        entry.recordInitialUpload(issuedAt, issuerIdentifierEntryId);

        // THEN
        assertThat(entry.getUploadCount()).isEqualTo(1);
        assertThat(entry.getCurrentStatusListJwtMetadata()).isEqualTo(
            new StatusListJwtMetadata(issuedAt, issuerIdentifierEntryId)
        );
    }

    @Test
    void recordSubsequentUpload_updatesIssuedAtAndKeepsIssuer() {
        // GIVEN
        var entry = new StatusListEntry(UUID.randomUUID(), UUID.randomUUID());
        var firstIssuedAt = Instant.parse("2026-01-01T00:00:00Z");
        var secondIssuedAt = Instant.parse("2026-01-02T00:00:00Z");
        var issuerIdentifierEntryId = UUID.randomUUID();
        entry.recordInitialUpload(firstIssuedAt, issuerIdentifierEntryId);

        // WHEN
        entry.recordSubsequentUpload(secondIssuedAt);

        // THEN
        assertThat(entry.getUploadCount()).isEqualTo(2);
        assertThat(entry.getCurrentStatusListJwtMetadata()).isEqualTo(
            new StatusListJwtMetadata(secondIssuedAt, issuerIdentifierEntryId)
        );
    }

    @Test
    void recordInitialUpload_rejectsInvalidStateAndMissingMetadata() {
        // GIVEN
        var entry = new StatusListEntry(UUID.randomUUID(), UUID.randomUUID());

        // WHEN / THEN
        var issuedAt = Instant.now();
        var issuerIdentifierEntryId = UUID.randomUUID();
        assertThatThrownBy(() -> entry.recordInitialUpload(null, issuerIdentifierEntryId)).isInstanceOf(
            IllegalArgumentException.class
        );
        assertThatThrownBy(() -> entry.recordInitialUpload(issuedAt, null)).isInstanceOf(
            IllegalArgumentException.class
        );
        entry.recordInitialUpload(issuedAt, issuerIdentifierEntryId);
        assertThatThrownBy(() -> entry.recordInitialUpload(issuedAt, issuerIdentifierEntryId)).isInstanceOf(
            IllegalStateException.class
        );
    }

    @Test
    void recordSubsequentUpload_allowsLegacyEntryWithoutIssuer() {
        // GIVEN a legacy entry with an upload count but no metadata
        var entry = new StatusListEntry(UUID.randomUUID(), UUID.randomUUID());
        entry.uploadCount = 1;
        var issuedAt = Instant.parse("2026-01-02T00:00:00Z");

        // WHEN
        entry.recordSubsequentUpload(issuedAt);

        // THEN
        assertThat(entry.getUploadCount()).isEqualTo(2);
        assertThat(entry.getCurrentStatusListJwtMetadata()).isEqualTo(new StatusListJwtMetadata(issuedAt, null));
    }

    @Test
    void recordSubsequentUpload_rejectsInvalidStateAndMissingMetadata() {
        // GIVEN
        var entry = new StatusListEntry(UUID.randomUUID(), UUID.randomUUID());

        // WHEN / THEN
        var issuedAt = Instant.now();
        assertThatThrownBy(() -> entry.recordSubsequentUpload(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> entry.recordSubsequentUpload(issuedAt)).isInstanceOf(IllegalStateException.class);
    }
}
