package com.elsaidi.TalebSaidi.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(packages = "com.elsaidi.TalebSaidi", importOptions = {ImportOption.DoNotIncludeTests.class})
public class ArchitectureRulesTest {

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
                    .because("Common module must be completely independent of all business modules");

    @ArchTest
    public static final ArchRule controllersMustNotAccessRepositoriesDirectly =
            noClasses()
                    .that().resideInAPackage("com.elsaidi.TalebSaidi..api..")
                    .should().dependOnClassesThat()
                    .resideInAPackage("com.elsaidi.TalebSaidi..infrastructure..")
                    .because("Controllers in API layer must interact through application services, never directly with infrastructure/repositories");

    @ArchTest
    public static final ArchRule domainMustNotDependOnOuterLayers =
            noClasses()
                    .that().resideInAPackage("com.elsaidi.TalebSaidi..domain..")
                    .should().dependOnClassesThat()
                    .resideInAnyPackage("com.elsaidi.TalebSaidi..api..", "com.elsaidi.TalebSaidi..infrastructure..")
                    .because("Domain model must remain clean and independent of web controllers and infrastructure adapters");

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
}
