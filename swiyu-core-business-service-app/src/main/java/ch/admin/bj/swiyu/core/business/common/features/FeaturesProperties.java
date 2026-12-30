package ch.admin.bj.swiyu.core.business.common.features;

import jakarta.annotation.PostConstruct;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Slf4j
@Data
@Validated
@ConfigurationProperties(prefix = "features")
public final class FeaturesProperties {

    @NotNull
    private Boolean eidartfe754VcSchema;

    @NotNull
    private Boolean eidartfe1220ProofOfPossession;

    @NotNull
    private Boolean eidartfe1204TrustAddDids;

    @NotNull
    private Boolean eidartfe7688StatusWriteOptimization;

    @NotNull
    private Boolean devopsStatusListDelete;

    @PostConstruct
    public void logFeatureFlags() {
        log.info(
            """
            Following features are configured:
              EIDARTFE_754_VC_SCHEMA:{},
              EIDARTFE_1220_PROOF_OF_POSSESSION:{},
              EIDARTFE_1204_TRUST_ADD_DIDS:{},
              EIDARTFE_7688_STATUS_WRITE_OPTIMIZATION:{},
              DEVOPS_STATUSLIST_DELETE:{}
            """,
            eidartfe754VcSchema,
            eidartfe1220ProofOfPossession,
            eidartfe1204TrustAddDids,
            eidartfe7688StatusWriteOptimization,
            devopsStatusListDelete
        );
    }
}
