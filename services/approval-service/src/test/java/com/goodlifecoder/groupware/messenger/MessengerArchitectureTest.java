package com.goodlifecoder.groupware.messenger;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * messenger 를 나중에 별도 서비스로 떼어낼 수 있게 approval 과의 경계를 고정한다.
 * 예외: 결재 이벤트를 받는 messenger → approval.event 하나만 허용한다.
 */
@AnalyzeClasses(packages = "com.goodlifecoder.groupware", importOptions = ImportOption.DoNotIncludeTests.class)
class MessengerArchitectureTest {

    @ArchTest
    static final ArchRule messenger_는_approval_을_import_하지_않는다_event_제외 =
            noClasses().that().resideInAPackage("..groupware.messenger..")
                    .should().dependOnClassesThat(
                            resideInAPackage("..groupware.approval..")
                                    .and(not(resideInAPackage("..groupware.approval.event.."))));

    @ArchTest
    static final ArchRule approval_event_는_messenger_event_패키지만_안다 =
            noClasses().that().resideInAPackage("..groupware.messenger..")
                    .and().resideOutsideOfPackage("..groupware.messenger.event..")
                    .should().dependOnClassesThat().resideInAPackage("..groupware.approval..");

    @ArchTest
    static final ArchRule approval_은_messenger_를_알지_못한다 =
            noClasses().that().resideInAPackage("..groupware.approval..")
                    .should().dependOnClassesThat().resideInAPackage("..groupware.messenger..");

    @ArchTest
    static final ArchRule common_은_기능_패키지에_의존하지_않는다 =
            noClasses().that().resideInAPackage("..groupware.common..")
                    .should().dependOnClassesThat().resideInAnyPackage("..groupware.approval..", "..groupware.messenger..");
}
