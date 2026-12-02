package com.tradewise;

import static com.tngtech.archunit.base.DescribedPredicate.describe;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

class ArchitectureTest {

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.tradewise");

    private static final String[] BROKER_SDK_PACKAGES = {
        "com.angelbroking..", "com.angelone..", "com.zerodhatech..", "com.upstox..", "co.dhan..", "com.dhan.."
    };

    @Test
    void commonDependsOnlyOnTheJdk() {
        classes().that().resideInAPackage("com.tradewise.common..")
                .should().onlyDependOnClassesThat().resideInAnyPackage("com.tradewise.common..", "java..")
                .check(CLASSES);
    }

    @Test
    void domainCoreIsFreeOfWebAndPersistence() {
        noClasses().that().resideInAnyPackage(
                        "com.tradewise.analysis..", "com.tradewise.strategy..",
                        "com.tradewise.risk..", "com.tradewise.backtest..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.tradewise.api..", "org.springframework.web..", "jakarta.servlet..",
                        "jakarta.persistence..")
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    @Test
    void riskIsIndependentOfAi() {
        noClasses().that().resideInAPackage("com.tradewise.risk..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.tradewise.ai..", "com.tradewise.strategy..", "com.tradewise.recommendation..")
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    @Test
    void aiCannotReachRiskOrStrategyLogic() {
        noClasses().that().resideInAPackage("com.tradewise.ai..")
                .should().dependOnClassesThat().resideInAnyPackage("com.tradewise.risk..", "com.tradewise.strategy..")
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    @Test
    void noCodeUsesBrokerOrderApis() {
        noClasses()
                .should().dependOnClassesThat(describe("broker SDK order types",
                        (JavaClass type) -> type.getSimpleName().contains("Order")
                                && type.getPackage().getName().matches(
                                        "(com\\.angelbroking|com\\.angelone|com\\.zerodhatech|com\\.upstox"
                                                + "|co\\.dhan|com\\.dhan)(\\..*)?")))
                .check(CLASSES);
    }

    @Test
    void noOrderPlacementTypesExist() {
        noClasses()
                .should().haveSimpleNameContaining("PlaceOrder")
                .orShould().haveSimpleNameContaining("OrderPlacement")
                .orShould().haveSimpleNameEndingWith("OrderService")
                .orShould().haveSimpleNameEndingWith("OrderClient")
                .check(CLASSES);
    }

    @Test
    void outboundHttpIsConfinedToAdapters() {
        noClasses().that().resideOutsideOfPackages(
                        "com.tradewise.marketdata.adapter..", "com.tradewise.ai..", "com.tradewise.notification..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "java.net.http..", "org.springframework.web.client..",
                        "org.springframework.web.reactive.function.client..", "okhttp3..", "org.apache.hc..")
                .orShould().dependOnClassesThat().resideInAnyPackage(BROKER_SDK_PACKAGES)
                .check(CLASSES);
    }

    @Test
    void tlsVerificationIsNeverReplaced() {
        noClasses()
                .should().implement(javax.net.ssl.TrustManager.class)
                .orShould().implement(javax.net.ssl.HostnameVerifier.class)
                .orShould().callMethod(javax.net.ssl.HttpsURLConnection.class, "setDefaultSSLSocketFactory",
                        javax.net.ssl.SSLSocketFactory.class)
                .orShould().callMethod(javax.net.ssl.HttpsURLConnection.class, "setDefaultHostnameVerifier",
                        javax.net.ssl.HostnameVerifier.class)
                .check(CLASSES);
    }

    @Test
    void modulesHaveNoCycles() {
        slices().matching("com.tradewise.(*)..").should().beFreeOfCycles().check(CLASSES);
    }

    @Test
    void paperFillsDoNotCallBrokers() {
        noClasses().that().resideInAPackage("com.tradewise.paper..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.tradewise.marketdata.adapter..", "java.net.http..", "org.springframework.web.client..")
                .check(CLASSES);
    }
}
