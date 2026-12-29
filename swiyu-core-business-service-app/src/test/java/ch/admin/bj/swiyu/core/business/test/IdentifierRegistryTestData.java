package ch.admin.bj.swiyu.core.business.test;

import static ch.admin.bj.swiyu.core.business.common.did.DidUtil.parseIdentifierEntryId;

import ch.admin.bj.swiyu.registry.identifier.domain.DidEntity;
import ch.admin.bj.swiyu.registry.identifier.domain.DidEntityRepository;
import ch.admin.bj.swiyu.registry.identifier.domain.DidType;
import ch.admin.bj.swiyu.registry.identifier.domain.IdentifierDatastoreEntity;
import ch.admin.bj.swiyu.registry.identifier.domain.IdentifierDatastoreEntityRepository;

public final class IdentifierRegistryTestData {

    private IdentifierRegistryTestData() {}

    public static void seedDidTdwLog(
        IdentifierDatastoreEntityRepository datastoreRepository,
        DidEntityRepository didEntityRepository,
        String did,
        String didLog
    ) {
        var id = parseIdentifierEntryId(did);
        var base = datastoreRepository
            .findById(id)
            .orElseGet(() -> datastoreRepository.saveAndFlush(new IdentifierDatastoreEntity(id)));
        didEntityRepository
            .findByBase_IdAndFileType(id, DidType.DID_TDW)
            .ifPresentOrElse(
                entity -> {
                    entity.updateContent(didLog);
                    didEntityRepository.saveAndFlush(entity);
                },
                () ->
                    didEntityRepository.saveAndFlush(new DidEntity(base, DidType.DID_TDW, didLog, "TEST.DIDURL/" + id))
            );
    }

    public static void clear(
        IdentifierDatastoreEntityRepository datastoreRepository,
        DidEntityRepository didEntityRepository
    ) {
        didEntityRepository.deleteAllInBatch();
        datastoreRepository.deleteAllInBatch();
    }
}
