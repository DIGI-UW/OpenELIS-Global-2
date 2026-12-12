package org.openelisglobal.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchUnitRunner;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.lang.annotation.Annotation;
import java.util.List;
import org.junit.runner.RunWith;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.dao.BaseDAO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoBeans;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBeans;

/**
 * Conventions for choosing a test base class. A test that autowires a DAO or
 * loads a DBUnit dataset extends {@link BaseWebContextSensitiveTest}, and
 * subclasses of it use real Spring beans. Only direct database access is
 * checked.
 */
@RunWith(ArchUnitRunner.class)
@AnalyzeClasses(packages = "org.openelisglobal", importOptions = ImportOption.OnlyIncludeTests.class)
public class TestArchitectureRulesTest {

    private static final String GUIDE = " (see .specify/guides/backend-testing-best-practices.md)";

    private static final List<Class<? extends Annotation>> BEAN_MOCKS = List.of(MockitoBean.class, MockitoBeans.class,
            MockitoSpyBean.class, MockitoSpyBeans.class);

    @ArchTest
    static final ArchRule databaseTestsExtendTheBaseClass = classes().should(extendBaseIfTheyTouchTheDatabase())
            .because("BaseWebContextSensitiveTest provides schema setup and state management" + GUIDE);

    @ArchTest
    static final ArchRule integrationTestsDoNotMockBeans = classes().that()
            .areAssignableTo(BaseWebContextSensitiveTest.class).should(notMockSpringBeans())
            .because("BaseWebContextSensitiveTest subclasses test real beans; to mock a collaborator, write a"
                    + " standalone MockMvc or Mockito test" + GUIDE);

    private static ArchCondition<JavaClass> extendBaseIfTheyTouchTheDatabase() {
        return new ArchCondition<JavaClass>(
                "extend BaseWebContextSensitiveTest if they autowire a DAO or load a DBUnit dataset") {
            @Override
            public void check(JavaClass testClass, ConditionEvents events) {
                if (testClass.isAssignableTo(BaseWebContextSensitiveTest.class)) {
                    return;
                }
                testClass.getFields().stream()
                        .filter(field -> field.isAnnotatedWith(Autowired.class) && isDao(field.getRawType()))
                        .forEach(field -> events.add(SimpleConditionEvent.violated(field,
                                field.getFullName() + " autowires DAO " + field.getRawType().getSimpleName())));
                testClass.getMethodCallsFromSelf().stream()
                        .filter(call -> call.getName().equals("executeDataSetWithStateManagement"))
                        .forEach(call -> events.add(SimpleConditionEvent.violated(call, call.getDescription())));
            }
        };
    }

    /** Several DAOs do not extend BaseDAO, so the name is checked as well. */
    private static boolean isDao(JavaClass type) {
        return type.isAssignableTo(BaseDAO.class) || type.getSimpleName().matches(".*(DAO|Dao)(Impl)?");
    }

    private static ArchCondition<JavaClass> notMockSpringBeans() {
        return new ArchCondition<JavaClass>("not mock Spring beans") {
            @Override
            public void check(JavaClass testClass, ConditionEvents events) {
                for (Class<? extends Annotation> mock : BEAN_MOCKS) {
                    if (testClass.isMetaAnnotatedWith(mock)) {
                        events.add(SimpleConditionEvent.violated(testClass, testClass.getName() + " mocks beans"));
                    }
                    testClass.getFields().stream().filter(field -> field.isMetaAnnotatedWith(mock))
                            .forEach(field -> events.add(
                                    SimpleConditionEvent.violated(field, field.getFullName() + " is a mocked bean")));
                }
            }
        };
    }
}
