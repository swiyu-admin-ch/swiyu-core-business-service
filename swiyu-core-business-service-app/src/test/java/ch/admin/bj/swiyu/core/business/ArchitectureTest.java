package ch.admin.bj.swiyu.core.business;

import static com.tngtech.archunit.base.DescribedPredicate.alwaysTrue;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.*;
import static com.tngtech.archunit.lang.conditions.ArchConditions.beAnnotatedWith;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.*;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import ch.admin.bj.swiyu.core.business.common.security.RequireActiveBusinessPartner;
import ch.admin.bj.swiyu.core.business.common.security.RequireActiveBusinessPartnerValidator;
import com.google.common.annotations.VisibleForTesting;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import com.tngtech.archunit.library.Architectures;
import com.tngtech.archunit.library.GeneralCodingRules;
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition;
import jakarta.persistence.Entity;
import java.util.Set;
import java.util.regex.Pattern;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Repository;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.*;

@AnalyzeClasses(
    packagesOf = { Application.class },
    importOptions = { ImportOption.DoNotIncludeTests.class, ImportOption.DoNotIncludeJars.class }
)
public class ArchitectureTest {

    @ArchTest
    public static final ArchTests codingRules = ArchTests.in(CodingRules.class);

    @ArchTest
    public static final ArchTests architectureRules = ArchTests.in(ArchitectureRules.class);

    @ArchTest
    public static final ArchTests namingRules = ArchTests.in(NamingRules.class);

    @ArchTest
    public static final ArchTests activePartnerGuardRules = ArchTests.in(ActivePartnerGuardRules.class);

    private static final Pattern MODULE_PACKAGE_PATTERN = Pattern.compile(
        "ch\\.admin\\.bj\\.swiyu\\.core\\.business\\.modules\\.([^.]+)(?:\\..*)?"
    );
    private static final Pattern MODULE_DOMAIN_PACKAGE_PATTERN = Pattern.compile(
        "ch\\.admin\\.bj\\.swiyu\\.core\\.business\\.modules\\.([^.]+)\\.domain(?:\\..*)?"
    );
    private static final String ROOT_PACKAGE = "ch.admin.bj.swiyu.core.business..";
    private static final String COMMON_PACKAGE = "ch.admin.bj.swiyu.core.business.common..";

    private static Architectures.LayeredArchitecture getArchitectureLayers() {
        return layeredArchitecture()
            .consideringAllDependencies()
            .optionalLayer(Layer.COMMON.layerName)
            .definedBy(Layer.COMMON.packageIdentifiers)
            .layer(Layer.API.layerName)
            .definedBy(Layer.API.packageIdentifiers)
            .layer(Layer.DOMAIN.layerName)
            .definedBy(Layer.DOMAIN.packageIdentifiers)
            .layer(Layer.SERVICE.layerName)
            .definedBy(Layer.SERVICE.packageIdentifiers)
            .optionalLayer(Layer.INFRASTRUCTURE.layerName)
            .definedBy(Layer.INFRASTRUCTURE.packageIdentifiers)
            .optionalLayer(Layer.WEB.layerName)
            .definedBy(Layer.WEB.packageIdentifiers)
            .whereLayer(Layer.WEB.layerName)
            .mayNotBeAccessedByAnyLayer()
            .ignoreDependency(JavaClass.Predicates.simpleName("DemoDataImportService"), alwaysTrue());
    }

    private static @NonNull ArchCondition<JavaMethod> onlyBeCalledFromTestsOrDemoDataImportService() {
        return new ArchCondition<>("only be called from tests or from DemoDataImportService") {
            @Override
            public void check(JavaMethod method, ConditionEvents events) {
                method
                    .getCallsOfSelf()
                    .forEach(call -> {
                        JavaClass caller = call.getOriginOwner();
                        var allowed =
                            caller.equals(method.getOwner()) || "DemoDataImportService".equals(caller.getSimpleName());
                        if (!allowed) {
                            events.add(
                                SimpleConditionEvent.violated(
                                    method,
                                    method.getFullName() +
                                        " is annotated with @VisibleForTesting but is called from production code: " +
                                        call.getDescription()
                                )
                            );
                        }
                    });
            }
        };
    }

    private static String moduleOf(String packageName) {
        var matcher = MODULE_PACKAGE_PATTERN.matcher(packageName);
        return matcher.matches() ? matcher.group(1) : null;
    }

    private static @NonNull ArchCondition<JavaClass> notAccessDomainPackageOfOtherModules() {
        return new ArchCondition<>("not access the domain package of another module") {
            @Override
            public void check(JavaClass origin, ConditionEvents events) {
                var originModule = moduleOf(origin.getPackageName());
                if (originModule == null) {
                    return;
                }
                // demodata -> allow all: the dataimport module may access every module's domain package
                if ("dataimport".equals(originModule)) {
                    return;
                }
                origin
                    .getDirectDependenciesFromSelf()
                    .forEach(dependency -> {
                        var targetPackage = dependency.getTargetClass().getPackageName();
                        var domainMatcher = MODULE_DOMAIN_PACKAGE_PATTERN.matcher(targetPackage);
                        if (domainMatcher.matches() && !originModule.equals(domainMatcher.group(1))) {
                            var targetModule = domainMatcher.group(1);
                            // management -> trust.domain: temporary until the deprecated trustVerificationStatus
                            // field is removed from BusinessPartnerDto.
                            // to remove in EID-7245: remove this exception
                            if ("management".equals(originModule) && "trust".equals(targetModule)) {
                                return;
                            }
                            events.add(
                                SimpleConditionEvent.violated(
                                    origin,
                                    "Module '" +
                                        originModule +
                                        "' accesses the domain package of module '" +
                                        targetModule +
                                        "': " +
                                        dependency.getDescription()
                                )
                            );
                        }
                    });
            }
        };
    }

    private static @NonNull ArchCondition<JavaMethod> noReturnTypeFromDomainPackageCondition() {
        return new ArchCondition<JavaMethod>("not have a return type from the domain layer") {
            @Override
            public void check(JavaMethod method, ConditionEvents events) {
                method
                    .getReturnType()
                    .getAllInvolvedRawTypes()
                    .stream()
                    .filter(type ->
                        type
                            .getPackageName()
                            .matches(Pattern.quote(ROOT_PACKAGE.replace("..", "")) + ".*\\.domain(\\..+)?")
                    )
                    .forEach(type ->
                        events.add(
                            SimpleConditionEvent.violated(
                                method,
                                method.getFullName() + " returns domain type: " + type.getName()
                            )
                        )
                    );
            }
        };
    }

    @Getter
    enum Layer {
        DOMAIN("Domain", "..domain.."),
        SERVICE("Service", "..service.."),
        API("Api", "..api.."),
        INFRASTRUCTURE("Infrastructure", "..infrastructure.."),
        WEB("Web", "..infrastructure.web.."),
        COMMON("Common", "..common..");

        final String layerName;
        final String[] packageIdentifiers;

        Layer(String layerName, String... packageIdentifiers) {
            this.layerName = layerName;
            this.packageIdentifiers = packageIdentifiers;
        }
    }

    @Getter
    enum Naming {
        DOMAIN("Domain", "..domain.."),
        REPOSITORY("Repository", "..domain.."),
        SERVICE("Service", "..service..", "..domain.."),
        MAPPER("Mapper", "..mapper.."),
        FACTORY("Factory", "..service..", "..infrastructure.."),
        CONTROLLER("Controller", "..web..");

        final String classNameEnding;
        final String[] packageIdentifiers;

        Naming(String nameEnding, String... packageIdentifiers) {
            this.classNameEnding = nameEnding;
            this.packageIdentifiers = packageIdentifiers;
        }
    }

    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    public static class CodingRules {

        @ArchTest
        public static final ArchRule classes_should_not_use_field_injection = noFields()
            .should(beAnnotatedWith("org.springframework.beans.factory.annotation.Autowired"))
            .because("field injection is evil, see http://olivergierke.de/2013/11/why-field-injection-is-evil/");

        @ArchTest
        static final ArchRule classes_should_not_throw_generic_exceptions =
            GeneralCodingRules.NO_CLASSES_SHOULD_THROW_GENERIC_EXCEPTIONS;

        @ArchTest
        static final ArchRule classes_should_not_use_java_util_logging =
            GeneralCodingRules.NO_CLASSES_SHOULD_USE_JAVA_UTIL_LOGGING;
    }

    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    public static class ArchitectureRules {

        @ArchTest
        static final ArchRule architecture_is_respected = getArchitectureLayers()
            .whereLayer(Layer.API.layerName)
            .mayOnlyBeAccessedByLayers(Layer.SERVICE.layerName, Layer.INFRASTRUCTURE.layerName)
            .whereLayer(Layer.DOMAIN.layerName)
            .mayOnlyBeAccessedByLayers(Layer.SERVICE.layerName)
            .whereLayer(Layer.INFRASTRUCTURE.layerName)
            .mayNotBeAccessedByAnyLayer()
            .allowEmptyShould(true);

        @ArchTest
        static final ArchRule services_should_not_return_domain_objects = methods()
            .that()
            .arePublic()
            .and()
            .areDeclaredInClassesThat()
            .areAnnotatedWith(Service.class)
            .and()
            .areDeclaredInClassesThat()
            .resideInAnyPackage(Layer.SERVICE.packageIdentifiers)
            .should(noReturnTypeFromDomainPackageCondition())
            .allowEmptyShould(true);

        @ArchTest
        static final ArchRule visibleForTesting_methods_only_called_from_tests_or_demoDataImportService = methods()
            .that()
            .areAnnotatedWith(VisibleForTesting.class)
            .should(onlyBeCalledFromTestsOrDemoDataImportService())
            .allowEmptyShould(true);

        @ArchTest
        static final ArchRule no_cycles_between_slices = SlicesRuleDefinition.slices()
            .matching("..core.business.(**)..")
            .should()
            .beFreeOfCycles();

        @ArchTest
        static final ArchRule no_cycles_between_modules = SlicesRuleDefinition.slices()
            .matching("..core.business.modules.(**)..")
            .should()
            .beFreeOfCycles();

        @ArchTest
        static final ArchRule commonModuleDependencies = classes()
            .that()
            .resideInAnyPackage(COMMON_PACKAGE)
            .should()
            .onlyDependOnClassesThat(resideInAnyPackage(COMMON_PACKAGE).or(resideOutsideOfPackage(ROOT_PACKAGE)));

        @ArchTest
        static final ArchRule modules_should_not_access_domain_of_other_modules = classes()
            .that()
            .resideInAPackage("ch.admin.bj.swiyu.core.business.modules..")
            .should(notAccessDomainPackageOfOtherModules())
            .allowEmptyShould(true);

        @ArchTest
        static final ArchRule noDependenciesBetweenModules = slices()
            .matching("ch.admin.bj.swiyu.core.business.modules.(*)..")
            .should()
            .notDependOnEachOther()
            // management -> identifier
            .ignoreDependency(
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.management.service.."),
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.identifier.service..")
            )
            // management -> identifier.api (e.g. IdentifierEntryFilterDto used in getVerificationProgress)
            .ignoreDependency(
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.management.service.."),
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.identifier.api..")
            )
            // management -> trust.config (TrustOnboardingSubmissionLimitProperties used to compute maxDateForTrustVerificationStatus)
            // to remove EID-7245: remove once deprecated maxDateForTrustVerificationStatus field is removed from BusinessPartnerDto
            .ignoreDependency(
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.management.service.."),
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.trust.config..")
            )
            .ignoreDependency(
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.management.service.."),
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.trust.domain..")
            )
            // trust -> management
            .ignoreDependency(
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.trust.service.."),
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.management.[api|service]..")
            )
            // trust.service -> management.domain (TrustOnboardingService reads the trusted business partner
            // identity to build PROFILE_CHANGE/RENEWAL submissions from verified partner data, EID-6620)
            .ignoreDependency(
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.trust.service.."),
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.management.domain..")
            )
            // trust.service.bpi -> management.domain (BPI event processor builds BusinessPartnerIdentity)
            .ignoreDependency(
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.trust.service.bpi.."),
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.management.domain..")
            )
            // email -> management (the publisher resolves the recipient from the partner id, so that
            // the trigger points do not each have to look up the contact person themselves)
            .ignoreDependency(
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.email.service.."),
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.management.service..")
            )
            // email -> trust (the nightly reminder job asks the trust module which submissions are
            // overdue for review; the query stays in the module that owns the data)
            .ignoreDependency(
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.email.service.."),
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.trust.service..")
            )
            // Email consumption generates the payment receipt through the payment service and gets it as a DTO.
            .ignoreDependency(
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.email.service.."),
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.payment.[api|service]..")
            )
            // status -> identifier
            .ignoreDependency(
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.status.service.."),
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.identifier.service..")
            )
            // status -> management
            .ignoreDependency(
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.status.service.."),
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.management.service..")
            )
            // trust -> documents
            .ignoreDependency(
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.trust.[service|infrastructure].."),
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.documents.[api|service]..")
            )
            // trust -> identifier
            .ignoreDependency(
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.trust.service.."),
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.identifier.service..")
            )
            // jobs -> any
            .ignoreDependency(
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.jobs.service.."),
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.(**).[api|service]..")
            )
            // offboarding -> any service: it orchestrates the deletion, each module owns its own data
            .ignoreDependency(
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.offboarding.service.."),
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.(**).service..")
            )
            // order -> management, identifier, trust: the product offer reads the partner, its DID limit and the
            // trust submission an order is for, and provisioning a settled order provisions the partner, creates the
            // DID slot or submits the trust submission; none of them knows the order module
            .ignoreDependency(
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.order.service.."),
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.management.service..")
            )
            .ignoreDependency(
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.order.service.."),
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.identifier.[api|service]..")
            )
            .ignoreDependency(
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.order.service.."),
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.trust.[api|service]..")
            )
            // Order checkout calls the payment module through its service and DTOs.
            .ignoreDependency(
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.order.service.."),
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.payment.[api|exceptions|service]..")
            )
            .ignoreDependency(
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.order.infrastructure.web.."),
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.payment.api..")
            )
            // payment -> management (validate the business partner exists before initiating a payment)
            .ignoreDependency(
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.payment.service.."),
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.management.service..")
            )
            // payment -> management.api (receipt generation reads the partner's name, uid and address)
            .ignoreDependency(
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.payment.service.."),
                resideInAPackage("ch.admin.bj.swiyu.core.business.modules.management.api..")
            )
            // demodata -> allow all
            .ignoreDependency(resideInAPackage("..core.business.modules.dataimport.."), alwaysTrue());
    }

    /**
     * Every write endpoint carries an explicit decision about the active-partner guard.
     */
    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    public static class ActivePartnerGuardRules {

        @ArchTest
        static final ArchRule write_endpoints_decide_on_the_active_partner_guard = methods()
            .that()
            .areDeclaredInClassesThat()
            .areAnnotatedWith(RestController.class)
            .and(areWriteEndpoints())
            .should(beGuardedOrExplicitlyNotGuarded());

        /**
         * Write endpoints that stay open for unprovisioned partners: creating a partner, ops and system endpoints.
         */
        private static final Set<String> NOT_GUARDED = Set.of(
            "BusinessPartnerInternalV2Controller.createBusinessPartner",
            "BusinessPartnerInternalV3Controller.createBusinessPartner",
            "BusinessPartnerInternalV2Controller.allowHardDelete",
            "BusinessPartnerInternalDevopsController.syncAllBusinessPartners",
            "BusinessPartnerInternalDevopsController.syncBusinessPartner",
            "StatusInternalDevopsController.deleteUnusedStatusListByBusinessPartner",
            "StatusInternalDevopsController.hardDeleteStatusListEntry"
        );

        private static DescribedPredicate<JavaMethod> areWriteEndpoints() {
            return new DescribedPredicate<>("are write endpoints") {
                @Override
                public boolean test(JavaMethod method) {
                    return (
                        method.isAnnotatedWith(PostMapping.class) ||
                        method.isAnnotatedWith(PutMapping.class) ||
                        method.isAnnotatedWith(PatchMapping.class) ||
                        method.isAnnotatedWith(DeleteMapping.class)
                    );
                }
            };
        }

        private static ArchCondition<JavaMethod> beGuardedOrExplicitlyNotGuarded() {
            return new ArchCondition<>(
                "be annotated with @RequireActiveBusinessPartner, call RequireActiveBusinessPartnerValidator.validateIsActive or be listed as not guarded"
            ) {
                @Override
                public void check(JavaMethod method, ConditionEvents events) {
                    var annotated = method.isAnnotatedWith(RequireActiveBusinessPartner.class);
                    var callsValidator = method
                        .getMethodCallsFromSelf()
                        .stream()
                        .anyMatch(
                            call ->
                                call.getTargetOwner().isEquivalentTo(RequireActiveBusinessPartnerValidator.class) &&
                                "validateIsActive".equals(call.getName())
                        );
                    var listed = NOT_GUARDED.contains(method.getOwner().getSimpleName() + "." + method.getName());
                    if (!annotated && !callsValidator && !listed) {
                        events.add(
                            SimpleConditionEvent.violated(
                                method,
                                method.getFullName() +
                                    " is a write endpoint without a decision about the active-partner guard"
                            )
                        );
                    }
                }
            };
        }
    }

    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    private static class NamingRules {

        @ArchTest
        static final ArchRule controllers = classes()
            .that()
            .areAnnotatedWith(RestController.class)
            .should()
            .haveSimpleNameEndingWith(Naming.CONTROLLER.classNameEnding)
            .andShould()
            .resideInAnyPackage(Naming.CONTROLLER.packageIdentifiers)
            .allowEmptyShould(true);

        @ArchTest
        static final ArchRule entities = classes()
            .that()
            .areAnnotatedWith(Entity.class)
            .should()
            .resideInAnyPackage(Naming.DOMAIN.packageIdentifiers)
            .allowEmptyShould(true);

        @ArchTest
        static final ArchRule repositories = classes()
            .that()
            .areAnnotatedWith(Repository.class)
            .should()
            .haveSimpleNameEndingWith(Naming.REPOSITORY.classNameEnding)
            .andShould()
            .resideInAnyPackage(Naming.REPOSITORY.packageIdentifiers)
            .allowEmptyShould(true);

        @ArchTest
        static final ArchRule services = classes()
            .that()
            .areAnnotatedWith(Service.class)
            .and()
            .haveSimpleNameEndingWith(Naming.SERVICE.classNameEnding)
            .should()
            .resideInAnyPackage(Naming.SERVICE.packageIdentifiers)
            .allowEmptyShould(true);

        @ArchTest
        static final ArchRule mappers = classes()
            .that()
            .areAnnotatedWith(Service.class)
            .and()
            .haveSimpleNameEndingWith(Naming.MAPPER.classNameEnding)
            .should()
            .resideInAnyPackage(Naming.MAPPER.packageIdentifiers)
            .allowEmptyShould(true);

        @ArchTest
        static final ArchRule interfaces_should_not_have_names_ending_with_the_word_interface = noClasses()
            .that()
            .areInterfaces()
            .should()
            .haveNameMatching(".*Interface");

        @ArchTest
        static final ArchRule interfaces_should_not_have_simple_class_names_containing_the_word_interface = noClasses()
            .that()
            .areInterfaces()
            .should()
            .haveSimpleNameContaining("Interface");

        @ArchTest
        static final ArchRule interfaces_must_not_be_placed_in_implementation_packages = noClasses()
            .that()
            .resideInAPackage("..service")
            .should()
            .beInterfaces()
            .allowEmptyShould(true);
    }
}
