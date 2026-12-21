package ch.admin.bj.swiyu.core.business.modules.management.domain;

import static ch.admin.bj.swiyu.core.business.common.service.LocalizedMapUtil.fromSingleName;
import static ch.admin.bj.swiyu.core.business.modules.management.domain.BusinessPartnerIdentityStatus.ACTIVE;
import static ch.admin.bj.swiyu.core.business.modules.management.domain.BusinessPartnerIdentityStatus.SUSPENDED;

import ch.admin.bj.swiyu.core.business.common.domain.Address;
import ch.admin.bj.swiyu.core.business.common.domain.AuditMetadata;
import ch.admin.bj.swiyu.core.business.common.domain.BusinessPartnerType;
import ch.admin.bj.swiyu.core.business.common.domain.Contact;
import ch.admin.bj.swiyu.core.business.common.exceptions.BusinessDataIntegrityViolationException;
import ch.admin.bj.swiyu.core.business.common.i18n.ValidLocalizedMap;
import com.google.common.annotations.VisibleForTesting;
import jakarta.persistence.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Map;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.Formula;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.NotFound;
import org.hibernate.annotations.NotFoundAction;
import org.hibernate.type.SqlTypes;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * Representation of a business entity (a private person, government organization or corporation) onboarded on the core service.
 */
@Entity
@Getter
@EntityListeners(AuditingEntityListener.class)
public class BusinessEntity {

    @Embedded
    @Valid
    private final AuditMetadata auditMetadata = new AuditMetadata();

    // Setter required for test data
    @Setter
    @Id
    private UUID id;

    @ValidLocalizedMap
    @NotNull
    @Column(columnDefinition = "jsonb")
    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String, @NotBlank @Size(max = 255) String> entityName;

    // Readonly field of {@link #entityName} with the default key, used in ORDER BY query.
    @Formula("(entity_name->>'default')")
    @Getter(AccessLevel.NONE)
    private String defaultEntityName;

    @Enumerated(EnumType.STRING)
    @NotNull
    private BusinessPartnerType type;

    @Version
    @NotNull
    private Long version;

    @NotNull
    private int payedForDidSlots;

    /**
     * First hard-delete safeguard: while false, CBS refuses every hard delete of this
     * partner, regardless of the caller. Toggled explicitly by ops via
     * {@link #allowHardDelete()} / {@link #unallowHardDelete()}; governmental institutions are
     * always locked to false.
     */
    @NotNull
    private boolean hardDeleteAllowed = true;

    @NotNull
    private boolean payedForTrustVerification;

    /**
     * Whether the partner may act productively. Partners created through the old path start provisioned; partners
     * created through V3 start unprovisioned until their base registration is provisioned.
     */
    @NotNull
    private boolean provisioned;

    @Embedded
    private Address address;

    private String uid;

    @Embedded
    @AttributeOverride(name = "email", column = @Column(name = "contact_email"))
    @AttributeOverride(name = "phone", column = @Column(name = "contact_phone"))
    @AttributeOverride(name = "correspondingLanguage", column = @Column(name = "contact_corresponding_language"))
    @AttributeOverride(name = "firstName", column = @Column(name = "contact_first_name"))
    @AttributeOverride(name = "lastName", column = @Column(name = "contact_last_name"))
    @Valid
    private Contact contact;

    /**
     * Read-only: the identity is written through {@code BusinessPartnerIdentityService} only, so that
     * TMS BPI events never touch (and never version-bump) this entity. Joined on {@link #id}, as the
     * identity id is the partner id; {@link NotFoundAction#IGNORE} because a partner may have no identity yet.
     */
    @OneToOne(fetch = FetchType.EAGER)
    @NotFound(action = NotFoundAction.IGNORE)
    @JoinColumn(name = "id", referencedColumnName = "business_partner_id", insertable = false, updatable = false)
    private BusinessPartnerIdentity businessPartnerIdentity;

    /**
     * Constructor for existing/demo partner data and tests: provisioned, with no pre-counted DID slots.
     * Portal creation uses the explicit {@link #createV2} and {@link #createV3} factories.
     */
    public BusinessEntity(
        UUID id,
        Map<String, String> entityName,
        Contact contact,
        BusinessPartnerType type,
        Address address,
        String uid
    ) {
        this(id, entityName, contact, type, address, uid, true);
    }

    private BusinessEntity(
        UUID id,
        Map<String, String> entityName,
        Contact contact,
        BusinessPartnerType type,
        Address address,
        String uid,
        boolean provisioned
    ) {
        this.provisioned = provisioned;
        this.id = id;
        this.entityName = entityName;
        this.contact = contact;
        this.type = type;
        this.payedForDidSlots = 0;
        this.payedForTrustVerification = false;
        this.address = address;
        this.uid = uid;
        applyGovernmentalHardDeleteGuard();
    }

    /**
     * Legacy V2 defaults: active immediately, with one paid-for DID slot.
     * The V2 service also creates the corresponding identifier entry.
     * @deprecated use {@link #createV3}; remove with the V2 endpoint.
     */
    @Deprecated(since = "4.22.1", forRemoval = true)
    @SuppressWarnings("java:S1133") // Removed together with the legacy V2 endpoint.
    public static BusinessEntity createV2(
        UUID id,
        Map<String, String> entityName,
        Contact contact,
        BusinessPartnerType type,
        Address address,
        String uid
    ) {
        var partner = new BusinessEntity(id, entityName, contact, type, address, uid, true);
        partner.payedForDidSlots = 1;
        return partner;
    }

    /** V3 defaults: unprovisioned, no paid-for DID slots; base-order delivery provides the first slot. */
    public static BusinessEntity createV3(
        UUID id,
        Map<String, String> entityName,
        Contact contact,
        BusinessPartnerType type,
        Address address,
        String uid
    ) {
        return new BusinessEntity(id, entityName, contact, type, address, uid, false);
    }

    /**
     * Convenience constructor for callers that only have a single-language name and a flat
     * email/phone contact (no contact-person name or language) only for tests.
     *
     * EID-6624 - check if this method can be removed, test data can be setup with propper constructor/methods maybe?
     */
    @VisibleForTesting
    public BusinessEntity(
        UUID id,
        String name,
        String contactEmail,
        BusinessPartnerType type,
        Address address,
        String uid,
        String contactPhone
    ) {
        this(id, fromSingleName(name), Contact.of(contactEmail, contactPhone), type, address, uid);
    }

    protected BusinessEntity() {
        // JPA
    }

    /**
     * Applies a partial update coming from the portal. Only the provided (non-null) fields are
     * changed; every other field keeps its current value so that unedited tiles are preserved.
     *
     * <p>A blank {@code name} or {@code uid} is ignored (never applied), so downstream systems
     * such as PAMS are never updated with an empty name. The caller decides whether name/uid may
     * be applied at all (they are owned by TMS once the identity is ACTIVE).
     */
    public BusinessEntity applyPartialUpdateFromPortal(String name, String uid, Contact contact, Address address) {
        if (name != null && !name.isBlank()) {
            this.entityName = fromSingleName(name);
        }
        if (uid != null && !uid.isBlank()) {
            this.uid = uid;
        }
        if (contact != null) {
            this.contact = contact;
        }
        if (address != null) {
            this.address = address;
        }
        return this;
    }

    /**
     * Applies an approved trust onboarding submission - a registration as well as a re-verification. The submission is
     * the state a trust officer decided on, so it wins over the current partner data. First name, last name and
     * correspondence language of the contact are kept: a submission carries them but must not apply them (EID-6620).
     *
     * <p>{@code contact} is never null here: every creation path supplies one - the create DTO has it as
     * {@code @NotNull}, the demo import falls back to {@link Contact#of} - and {@code contact_email} is NOT NULL since
     * the initial schema, so a stored row never materialises the embeddable as null either.
     */
    public BusinessEntity update(
        Map<String, String> entityName,
        String contactEmail,
        Address address,
        String uid,
        String contactPhone
    ) {
        this.entityName = entityName;
        // EID-6624 - clarify with Business what the expected behavior should be. Why are we just taking the email/phone from submission?
        this.contact = new Contact(
            this.contact.getFirstName(),
            this.contact.getLastName(),
            contactEmail,
            contactPhone,
            this.contact.getCorrespondingLanguage()
        );
        this.address = address;
        this.uid = uid;
        return this;
    }

    /**
     * Changes the partner type. Changing it to GOVERNMENTAL_INSTITUTION locks the hard-delete
     * safeguard.
     */
    public void changeType(BusinessPartnerType type) {
        this.type = type;
        applyGovernmentalHardDeleteGuard();
    }

    /**
     * Arms the partner for hard delete. Refused for governmental institutions - they
     * must never be hard-deletable.
     */
    public void allowHardDelete() {
        if (type == BusinessPartnerType.GOVERNMENTAL_INSTITUTION) {
            throw new BusinessDataIntegrityViolationException(
                "Hard delete cannot be allowed for a governmental institution."
            );
        }
        this.hardDeleteAllowed = true;
    }

    /**
     * Locks the partner against hard delete.
     */
    public void unallowHardDelete() {
        this.hardDeleteAllowed = false;
    }

    /**
     * Returns true if the business partner identity is currently ACTIVE (trusted).
     */
    public boolean isBusinessPartnerIdentityActive() {
        return (businessPartnerIdentity != null && businessPartnerIdentity.getStatus() == ACTIVE);
    }

    /** The partner's base registration is provisioned: it may act productively from now on. */
    public void markAsProvisioned() {
        this.provisioned = true;
    }

    public void addPayedForDidSlots(int slots) {
        this.payedForDidSlots += slots;
    }

    public void payedForTrustVerification() {
        this.payedForTrustVerification = true;
    }

    @VisibleForTesting
    public void overwriteFrom(BusinessEntity source) {
        // id & version cannot be overwritten (DemoData constraints)
        this.entityName = source.entityName;
        this.contact = source.contact;
        this.type = source.type;
        this.payedForDidSlots = source.payedForDidSlots;
        this.payedForTrustVerification = source.payedForTrustVerification;
        this.hardDeleteAllowed = source.hardDeleteAllowed;
        this.provisioned = source.provisioned;
        this.uid = source.uid;
        applyGovernmentalHardDeleteGuard();
    }

    private void applyGovernmentalHardDeleteGuard() {
        if (type == BusinessPartnerType.GOVERNMENTAL_INSTITUTION) {
            this.hardDeleteAllowed = false;
        }
    }

    /**
     * Gets the name of the BP from BPI or BP, depending on the trust state
     *
     * @return LocalizedMap
     */
    public Map<String, String> getEffectiveName() {
        // If BPI is ACTIVE or SUSPENDED the trust management service owns the canonical name.
        // Otherwise, use the self-declared entity name.
        var bpi = this.getBusinessPartnerIdentity();
        if (bpi != null && (bpi.getStatus() == ACTIVE || bpi.getStatus() == SUSPENDED) && bpi.getEntityName() != null) {
            return bpi.getEntityName();
        } else {
            return this.getEntityName();
        }
    }
}
