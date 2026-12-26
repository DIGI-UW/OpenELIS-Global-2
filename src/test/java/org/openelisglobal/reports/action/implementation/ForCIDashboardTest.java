package org.openelisglobal.reports.action.implementation;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.image.service.ImageService;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.project.service.ProjectService;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

public class ForCIDashboardTest {

    private Object previousFactory;

    @Before
    public void setUp() {
        previousFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        AutowireCapableBeanFactory mockFactory = mock(AutowireCapableBeanFactory.class);
        when(mockFactory.getBean(ImageService.class)).thenReturn(mock(ImageService.class));
        when(mockFactory.getBean(OrganizationService.class)).thenReturn(mock(OrganizationService.class));
        when(mockFactory.getBean(ProjectService.class)).thenReturn(mock(ProjectService.class));
        ReflectionTestUtils.setField(SpringContext.class, "factory", mockFactory);
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
    }

    private ForCIDashboard dashboardFor(String indic) {
        ForCIDashboard dashboard = new ForCIDashboard();
        ReflectionTestUtils.setField(dashboard, "indicStr", indic);
        return dashboard;
    }

    @Test
    public void writeAble_returnsFalseWithoutThrowingForNonNumericResults() {
        String[] nonNumeric = { "Invalid", "invalid", "ND", "TND", "Failed", "Pending", "ND (Not Detected)", "", "   ",
                "NaN", "Infinity", ">invalid", null };
        ForCIDashboard unsuppressed = dashboardFor("28:Unsuppressed VL");
        ForCIDashboard suppressed = dashboardFor("28:Suppressed VL");

        for (String value : nonNumeric) {
            assertFalse("Expected Unsuppressed VL to exclude: " + value, unsuppressed.writeAble(value));
            assertFalse("Expected Suppressed VL to exclude: " + value, suppressed.writeAble(value));
        }
    }

    @Test
    public void writeAble_handlesUpperBoundViralLoads() {
        ForCIDashboard unsuppressed = dashboardFor("28:Unsuppressed VL");
        ForCIDashboard suppressed = dashboardFor("28:Suppressed VL");

        assertTrue(unsuppressed.writeAble(">1000000"));
        assertTrue(unsuppressed.writeAble(">=1000"));
        assertFalse(unsuppressed.writeAble(">500"));

        assertFalse(suppressed.writeAble(">1000000"));
        assertFalse(suppressed.writeAble(">=1000"));
        assertFalse(suppressed.writeAble(">500"));
    }

    @Test
    public void writeAble_respectsNumericThresholdBoundaries() {
        ForCIDashboard unsuppressed = dashboardFor("28:Unsuppressed VL");
        ForCIDashboard suppressed = dashboardFor("28:Suppressed VL");

        assertFalse(unsuppressed.writeAble("999"));
        assertTrue(unsuppressed.writeAble("1000"));
        assertTrue(unsuppressed.writeAble("1001"));

        assertTrue(suppressed.writeAble("999"));
        assertFalse(suppressed.writeAble("1000"));
        assertFalse(suppressed.writeAble("1001"));
    }

    @Test
    public void writeAble_preservesSpecialTokenHandling() {
        ForCIDashboard unsuppressed = dashboardFor("28:Unsuppressed VL");
        ForCIDashboard suppressed = dashboardFor("28:Suppressed VL");

        assertTrue(unsuppressed.writeAble("Log7"));
        assertFalse(unsuppressed.writeAble("L"));
        assertFalse(unsuppressed.writeAble("X"));
        assertFalse(unsuppressed.writeAble("<20"));

        assertTrue(suppressed.writeAble("L"));
        assertTrue(suppressed.writeAble("<20"));
        assertFalse(suppressed.writeAble("X"));
    }

    @Test
    public void merge_handlesShorterLineWithoutThrowing() {
        ForCIDashboard dashboard = dashboardFor("28:Unsuppressed VL");
        String[] base = { "ACC-1", "", "existing", "" };
        String[] line = { "ACC-1", "filled" };

        dashboard.merge(base, line);

        assertArrayEquals(new String[] { "ACC-1", "filled", "existing", "" }, base);
    }
}
