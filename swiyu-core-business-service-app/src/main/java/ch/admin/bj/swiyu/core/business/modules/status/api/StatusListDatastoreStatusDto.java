package ch.admin.bj.swiyu.core.business.modules.status.api;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(name = "StatusListDatastoreStatus", enumAsRef = true, description = "Status of a status list datastore entry.")
public enum StatusListDatastoreStatusDto {
    ACTIVE,
    DEACTIVATED,
    DISABLED,
    SETUP,
}
