package com.rockernun.goodsorder;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

class ArchitectureTest {

    private static final JavaClasses PRODUCTION_CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.rockernun.goodsorder");

    @Test
    @DisplayName("ADR-0007 domain은 application을 모른다")
    void domainMustNotDependOnApplication() {
        noClasses()
                .that().resideInAPackage("com.rockernun.goodsorder.domain..")
                .should().dependOnClassesThat()
                .resideInAPackage("com.rockernun.goodsorder.application..")
                .check(PRODUCTION_CLASSES);
    }

    @Test
    @DisplayName("ADR-0007 domain은 adapter를 모른다")
    void domainMustNotDependOnAdapter() {
        noClasses()
                .that().resideInAPackage("com.rockernun.goodsorder.domain..")
                .should().dependOnClassesThat()
                .resideInAPackage("com.rockernun.goodsorder.adapter..")
                .check(PRODUCTION_CLASSES);
    }

    @Test
    @DisplayName("ADR-0007 domain은 Spring을 모른다")
    void domainMustNotDependOnSpring() {
        noClasses()
                .that().resideInAPackage("com.rockernun.goodsorder.domain..")
                .should().dependOnClassesThat()
                .resideInAPackage("org.springframework..")
                .check(PRODUCTION_CLASSES);
    }

    @Test
    @DisplayName("ADR-0007 application은 adapter를 모른다")
    void applicationMustNotDependOnAdapter() {
        noClasses()
                .that().resideInAPackage("com.rockernun.goodsorder.application..")
                .should().dependOnClassesThat()
                .resideInAPackage("com.rockernun.goodsorder.adapter..")
                .check(PRODUCTION_CLASSES);
    }

    @Test
    @DisplayName("ADR-0007 application은 jakarta.persistence를 모른다 — flush·em은 포트 뒤에 둔다")
    void applicationMustNotDependOnJakartaPersistence() {
        noClasses()
                .that().resideInAPackage("com.rockernun.goodsorder.application..")
                .should().dependOnClassesThat()
                .resideInAPackage("jakarta.persistence..")
                .check(PRODUCTION_CLASSES);
    }
}
