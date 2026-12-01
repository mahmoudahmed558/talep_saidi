package com.elsaidi.TalebSaidi.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.List;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Automated Modular Monolith Boundary Enforcement (ARC-004, QA-009, final.pdf §6.3 & §12.6).
 *
 * <p>Enforces across all 12 domain modules + {@code common}:
 * <ol>
 *   <li>{@code common} never depends on any business module.</li>
 *   <li>No module may access another module's {@code ..infrastructure..} repositories/adapters.</li>
 *   <li>No module may import another module's JPA {@code @Entity} internals.</li>
 *   <li>Controllers never bypass application services to touch repositories, {@code JdbcClient}, {@code JdbcTemplate}, or {@code EntityManager}.</li>
 *   <li>Controllers never expose JPA {@code @Entity} classes directly as return types.</li>
 *   <li>{@code ..domain..} models remain pure and never depend on {@code ..api..} or {@code ..infrastructure..}.</li>
 *   <li>{@code media} vendor adapters remain strictly isolated behind {@code VideoProvider} SPI (MED-002).</li>
 * </ol></p>
 */
@AnalyzeClasses(packages = "com.elsaidi.TalebSaidi", importOptions = {ImportOption.DoNotIncludeTests.class})
public class ArchitectureRulesTest {

    private static final List<String> BUSINESS_MODULES = List.of(
            "identity",
            "teacherspace",
            "catalog",
            "media",
            "enrollment",
            "learning",
            "assessment",
            "grading",
            "review",
            "notification",
            "audit",
            "platform"
    );

    @ArchTest
    public static final ArchRule commonMustNotDependOnBusinessModules =
            noClasses()
                    .that().resideInAPackage("com.elsaidi.TalebSaidi.common..")
                    .should().dependOnClassesThat()
                    .resideInAnyPackage(
                            "com.elsaidi.TalebSaidi.identity..",
                            "com.elsaidi.TalebSaidi.teacherspace..",
                            "com.elsaidi.TalebSaidi.catalog..",
                            "com.elsaidi.TalebSaidi.media..",
                            "com.elsaidi.TalebSaidi.enrollment..",
                            "com.elsaidi.TalebSaidi.learning..",
                            "com.elsaidi.TalebSaidi.assessment..",
                            "com.elsaidi.TalebSaidi.grading..",
                            "com.elsaidi.TalebSaidi.review..",
                            "com.elsaidi.TalebSaidi.notification..",
                            "com.elsaidi.TalebSaidi.audit..",
                            "com.elsaidi.TalebSaidi.platform.."
                    )
                    .because("Common module must be completely independent of all business modules (QA-009)");

    @ArchTest
    public static void modulesMustNeverDependOnAnotherModulesInfrastructure(JavaClasses classes) {
        for (String module : BUSINESS_MODULES) {
            String moduleRoot = "com.elsaidi.TalebSaidi." + module + "..";
            String moduleInfra = "com.elsaidi.TalebSaidi." + module + ".infrastructure..";
            noClasses()
                    .that().resideOutsideOfPackage(moduleRoot)
                    .should().dependOnClassesThat()
                    .resideInAPackage(moduleInfra)
                    .allowEmptyShould(true)
                    .because("Module '" + module + "' infrastructure internals must never be imported by other modules (QA-009)")
                    .check(classes);
        }
    }

    @ArchTest
    public static void modulesMustNeverDependOnAnotherModulesJpaEntities(JavaClasses classes) {
        for (String module : BUSINESS_MODULES) {
            String moduleRoot = "com.elsaidi.TalebSaidi." + module + "..";
            String moduleDomain = "com.elsaidi.TalebSaidi." + module + ".domain..";
            noClasses()
                    .that().resideOutsideOfPackage(moduleRoot)
                    .should().dependOnClassesThat()
                    .resideInAPackage(moduleDomain)
                    .andShould().dependOnClassesThat().areAnnotatedWith(Entity.class)
                    .allowEmptyShould(true)
                    .because("JPA @Entity classes in '" + module + "' are private persistence models and must never leak across modules (QA-009)");
            // Explicit check using predicate so both conditions apply to the same target class:
            noClasses()
                    .that().resideOutsideOfPackage(moduleRoot)
                    .should().dependOnClassesThat(
                            com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage(moduleDomain)
                                    .and(com.tngtech.archunit.base.DescribedPredicate.describe(
                                            "annotated with @Entity",
                                            c -> c.isAnnotatedWith(Entity.class))))
                    .allowEmptyShould(true)
                    .because("JPA @Entity classes in '" + module + "' must never be imported by another module (QA-009)")
                    .check(classes);
        }
    }

    @ArchTest
    public static final ArchRule controllersMustNotAccessRepositoriesOrDatabaseClientsDirectly =
            noClasses()
                    .that().resideInAPackage("com.elsaidi.TalebSaidi..api..")
                    .and().haveSimpleNameEndingWith("Controller")
                    .should().dependOnClassesThat()
                    .resideInAPackage("com.elsaidi.TalebSaidi..infrastructure..")
                    .orShould().dependOnClassesThat().areAssignableTo(JdbcClient.class)
                    .orShould().dependOnClassesThat().areAssignableTo(JdbcTemplate.class)
                    .orShould().dependOnClassesThat().areAssignableTo(EntityManager.class)
                    .because("Controllers must interact strictly through application services, never directly with repositories or SQL/JPA clients (QA-009)");

    @ArchTest
    public static final ArchRule controllerEndpointsMustNeverReturnJpaEntities =
            methods()
                    .that().areDeclaredInClassesThat().resideInAPackage("com.elsaidi.TalebSaidi..api..")
                    .and().areDeclaredInClassesThat().haveSimpleNameEndingWith("Controller")
                    .and().arePublic()
                    .should().notHaveRawReturnType(
                            com.tngtech.archunit.base.DescribedPredicate.describe(
                                    "a JPA @Entity",
                                    c -> c.isAnnotatedWith(Entity.class)))
                    .because("REST Controllers must return explicit DTOs/ApiResponse, never JPA @Entity classes (QA-008, QA-009)");

    @ArchTest
    public static final ArchRule domainMustNotDependOnOuterLayers =
            noClasses()
                    .that().resideInAPackage("com.elsaidi.TalebSaidi..domain..")
                    .should().dependOnClassesThat()
                    .resideInAnyPackage(
                            "com.elsaidi.TalebSaidi..api..",
                            "com.elsaidi.TalebSaidi..infrastructure..",
                            "org.springframework.web..",
                            "jakarta.servlet.."
                    )
                    .because("Domain model must remain clean and independent of web controllers and infrastructure adapters (QA-009)");

    @ArchTest
    public static final ArchRule mediaApplicationMustNotDependOnVendorAdapters =
            noClasses()
                    .that().resideInAPackage("com.elsaidi.TalebSaidi.media.application..")
                    .should().dependOnClassesThat()
                    .resideInAPackage("com.elsaidi.TalebSaidi.media.infrastructure.video..")
                    .because("VideoProvider SPI and media application layer must remain strictly vendor-agnostic (MED-002)");

    @ArchTest
    public static final ArchRule otherModulesMustNotDependOnMediaInfrastructure =
            noClasses()
                    .that().resideOutsideOfPackage("com.elsaidi.TalebSaidi.media..")
                    .should().dependOnClassesThat()
                    .resideInAPackage("com.elsaidi.TalebSaidi.media.infrastructure..")
                    .because("Vendor-specific video adapters and media persistence must never leak into catalog, learning, or any other module (MED-002)");

    @ArchTest
    public static final ArchRule assessmentApplicationAndDomainMustNotDependOnExtractionVendorAdapters =
            noClasses()
                    .that().resideInAnyPackage(
                            "com.elsaidi.TalebSaidi.assessment.domain..",
                            "com.elsaidi.TalebSaidi.assessment.application..")
                    .should().dependOnClassesThat()
                    .resideInAPackage("com.elsaidi.TalebSaidi.assessment.infrastructure.extraction..")
                    .because("QuestionExtractionProvider SPI and assessment domain/application layers must remain strictly vendor-agnostic (Wave 06 ISS-06)");
}
