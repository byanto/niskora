package com.niskora;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

/** No AWS SDK type crosses the Object Storage port; only its adapter knows the SDK. */
class StorageRulesTest {

  private static final JavaClasses PRODUCTION =
      new ClassFileImporter()
          .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
          .importPackages("com.niskora");

  @Test
  void onlyTheStorageAdapterUsesTheAwsSdk() {
    noClasses()
        .that()
        .resideOutsideOfPackage("com.niskora.common.storage..")
        .should()
        .dependOnClassesThat()
        .resideInAPackage("software.amazon.awssdk..")
        .because("callers see only ObjectStorage and its types")
        .check(PRODUCTION);
  }
}
