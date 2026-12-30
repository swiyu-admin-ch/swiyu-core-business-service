package ch.admin.bj.swiyu.registry.status.service;

import static ch.admin.bj.swiyu.registry.status.api.DatastoreStatusDto.ACTIVE;
import static ch.admin.bj.swiyu.registry.status.api.DatastoreStatusDto.SETUP;
import static org.assertj.core.api.Assertions.assertThat;

import ch.admin.bj.swiyu.registry.status.StatusRegistryTestConfig;
import ch.admin.bj.swiyu.registry.status.domain.StatusListDatastoreEntityRepository;
import ch.admin.bj.swiyu.registry.status.domain.VcEntityRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(initializers = StatusRegistryTestConfig.Initializer.class)
@DataJpaTest
@Import({ StatusRegistryTestConfig.class, StatusListRegistryService.class })
class StatusListRegistryServiceIT {

    @Autowired
    private StatusListRegistryService statusListRegistryService;

    @Autowired
    private StatusListDatastoreEntityRepository statusListDatastoreEntityRepository;

    @Autowired
    private VcEntityRepository vcEntityRepository;

    @Autowired
    private StatusListDatastoreEntityRepository datastoreEntityRepository;

    @BeforeEach
    void setUp() {
        vcEntityRepository.deleteAllInBatch();
        statusListDatastoreEntityRepository.deleteAllInBatch();
    }

    @Test
    void createDatastoreEntry() {
        // WHEN
        var entity = this.statusListRegistryService.createDatastoreEntry();
        // THEN
        assertThat(entity.id()).isNotNull();
        assertThat(entity.status()).isEqualTo(SETUP);
    }

    @Test
    void publishStatusList() {
        // GIVEN
        var tokenStatusListJWT =
            "HEADER.ewogICJleHAiOiAyMjkxNzIwMTcwLAogICJpYXQiOiAxNjg2OTIwMTcwLAogICJpc3MiOiAiZGlkOnRkdzowMDAwOmV4YW1wbGU6IiwKICAic3RhdHVzX2xpc3QiOiB7CiAgICAiYml0cyI6IDEsCiAgICAibHN0IjogImVOcmJ1UmdBQWhjQlhRIgogIH0sCiAgInN1YiI6ICJodHRwczovL2V4YW1wbGUuY29tL3N0YXR1c2xpc3RzLzEuand0Igp9.SIGNATURE";
        var id = this.statusListRegistryService.createDatastoreEntry().id();
        // WHEN
        var entity = this.statusListRegistryService.publishStatusList(id, tokenStatusListJWT);
        // THEN
        assertThat(entity.id()).isEqualTo(id);
        assertThat(entity.status()).isEqualTo(ACTIVE);
        assertThat(entity.files().get("TokenStatusListJWT").isConfigured()).isTrue();
        assertThat(entity.files().get("TokenStatusListJWT").readUri()).isEqualTo("TEST.DATAURL/%s.jwt".formatted(id));
    }

    @Test
    void findStatusListMetadata_returnsDatastoreAndVcMetadata() {
        // GIVEN
        var tokenStatusListJWT =
            "HEADER.ewogICJleHAiOiAyMjkxNzIwMTcwLAogICJpYXQiOiAxNjg2OTIwMTcwLAogICJpc3MiOiAiZGlkOnRkdzowMDAwOmV4YW1wbGU6IiwKICAic3RhdHVzX2xpc3QiOiB7CiAgICAiYml0cyI6IDEsCiAgICAibHN0IjogImVOcmJ1UmdBQWhjQlhRIgogIH0sCiAgInN1YiI6ICJodHRwczovL2V4YW1wbGUuY29tL3N0YXR1c2xpc3RzLzEuand0Igp9.SIGNATURE";
        var id = statusListRegistryService.createDatastoreEntry().id();
        statusListRegistryService.publishStatusList(id, tokenStatusListJWT);

        // WHEN
        var metadata = statusListRegistryService.findStatusListMetadata(id);

        // THEN
        assertThat(metadata).isPresent();
        var registryMetadata = metadata.get();
        assertThat(registryMetadata.id()).isEqualTo(id);
        assertThat(registryMetadata.status()).isEqualTo(ACTIVE);
        assertThat(registryMetadata.createdAt()).isNotNull();
        assertThat(registryMetadata.lastModifiedAt()).isNotNull();
        assertThat(registryMetadata.vcs()).hasSize(1);
        var vcMetadata = registryMetadata.vcs().getFirst();
        assertThat(vcMetadata.vcType()).isEqualTo("TokenStatusListJWT");
        assertThat(vcMetadata.isConfigured()).isTrue();
        assertThat(vcMetadata.readUri()).isEqualTo("TEST.DATAURL/%s.jwt".formatted(id));
        assertThat(vcMetadata.createdAt()).isNotNull();
        assertThat(vcMetadata.lastModifiedAt()).isNotNull();
    }

    @Test
    void findStatusListMetadata_returnsSetupDatastoreWithNotConfiguredVc() {
        // GIVEN
        var id = statusListRegistryService.createDatastoreEntry().id();

        // WHEN
        var metadata = statusListRegistryService.findStatusListMetadata(id);

        // THEN
        assertThat(metadata).isPresent();
        assertThat(metadata.get().status()).isEqualTo(SETUP);
        assertThat(metadata.get().vcs()).hasSize(1);
        var vcMetadata = metadata.get().vcs().getFirst();
        assertThat(vcMetadata.vcType()).isEqualTo("TokenStatusListJWT");
        assertThat(vcMetadata.isConfigured()).isFalse();
        assertThat(vcMetadata.readUri()).isEqualTo("TEST.DATAURL/%s.jwt".formatted(id));
        assertThat(vcMetadata.createdAt()).isNull();
        assertThat(vcMetadata.lastModifiedAt()).isNull();
    }

    @Test
    void findStatusListMetadata_returnsEmptyForUnknownId() {
        // WHEN / THEN
        assertThat(statusListRegistryService.findStatusListMetadata(UUID.randomUUID())).isEmpty();
    }

    @Test
    void findStatusListMetadata_byIds_returnsMetadataForExistingEntriesOnly() {
        // GIVEN a published entry, a setup entry and an unknown id
        var tokenStatusListJWT =
            "HEADER.ewogICJleHAiOiAyMjkxNzIwMTcwLAogICJpYXQiOiAxNjg2OTIwMTcwLAogICJpc3MiOiAiZGlkOnRkdzowMDAwOmV4YW1wbGU6IiwKICAic3RhdHVzX2xpc3QiOiB7CiAgICAiYml0cyI6IDEsCiAgICAibHN0IjogImVOcmJ1UmdBQWhjQlhRIgogIH0sCiAgInN1YiI6ICJodHRwczovL2V4YW1wbGUuY29tL3N0YXR1c2xpc3RzLzEuand0Igp9.SIGNATURE";
        var publishedId = statusListRegistryService.createDatastoreEntry().id();
        statusListRegistryService.publishStatusList(publishedId, tokenStatusListJWT);
        var setupId = statusListRegistryService.createDatastoreEntry().id();
        var unknownId = UUID.randomUUID();

        // WHEN
        var metadata = statusListRegistryService.findStatusListMetadata(List.of(publishedId, setupId, unknownId));

        // THEN
        assertThat(metadata).containsOnlyKeys(publishedId, setupId);
        assertThat(metadata.get(publishedId).status()).isEqualTo(ACTIVE);
        assertThat(metadata.get(publishedId).vcs().getFirst().isConfigured()).isTrue();
        assertThat(metadata.get(setupId).status()).isEqualTo(SETUP);
        assertThat(metadata.get(setupId).vcs().getFirst().isConfigured()).isFalse();
        assertThat(metadata.get(setupId).vcs().getFirst().readUri()).isEqualTo(
            "TEST.DATAURL/%s.jwt".formatted(setupId)
        );
    }

    @Test
    void findStatusListMetadata_byEmptyIds_returnsEmptyMap() {
        // WHEN / THEN
        assertThat(statusListRegistryService.findStatusListMetadata(List.of())).isEmpty();
    }
}
