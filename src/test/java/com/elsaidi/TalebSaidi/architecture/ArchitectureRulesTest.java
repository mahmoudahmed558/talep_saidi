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
                    .that().resideInAPackage("..common..")
                    .should().dependOnClassesThat()
                    .resideInAnyPackage(
                            "..identity..", "..teacherspace..", "..catalog..",
                            "..media..", "..enrollment..", "..learning..",
                            "..assessment..", "..grading..", "..review..",
                            "..notification..", "..audit.."
                    )
                    .because("Common module must be completely independent of all business modules");

    @ArchTest
    public static final ArchRule controllersMustNotAccessRepositoriesDirectly =
            noClasses()
                    .that().resideInAPackage("..api..")
                    .should().dependOnClassesThat()
                    .resideInAPackage("..infrastructure..")
                    .because("Controllers in API layer must interact through application services, never directly with infrastructure/repositories");

    @ArchTest
    public static final ArchRule domainMustNotDependOnOuterLayers =
            noClasses()
                    .that().resideInAPackage("..domain..")
                    .should().dependOnClassesThat()
                    .resideInAnyPackage("..api..", "..infrastructure..")
                    .because("Domain model must remain clean and independent of web controllers and infrastructure adapters");
}
