package org.openelisglobal.reports.action.implementation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.project.service.ProjectService;
import org.openelisglobal.project.valueholder.Project;
import org.openelisglobal.reports.action.implementation.reportBeans.CSVColumnBuilder;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.MessageSource;
import org.springframework.test.util.ReflectionTestUtils;

public class ProjectReportValidationTest {

    private AutowireCapableBeanFactory previousFactory;
    private Object previousMessageUtilInstance;
    private ProjectService projectService;

    @Before
    public void setUp() {
        previousFactory = (AutowireCapableBeanFactory) ReflectionTestUtils.getField(SpringContext.class, "factory");
        previousMessageUtilInstance = ReflectionTestUtils.getField(MessageUtil.class, "instance");

        AutowireCapableBeanFactory factory = mock(AutowireCapableBeanFactory.class);
        projectService = mock(ProjectService.class);
        when(factory.getBean(ProjectService.class)).thenReturn(projectService);

        MessageSource messageSource = mock(MessageSource.class);
        when(messageSource.getMessage(anyString(), any(), any())).thenReturn("error");
        when(factory.getBean(MessageSource.class)).thenReturn(messageSource);
        MessageUtil.setMessageSource(messageSource);

        ReflectionTestUtils.setField(SpringContext.class, "factory", factory);
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
        ReflectionTestUtils.setField(MessageUtil.class, "instance", previousMessageUtilInstance);
    }

    @Test
    public void forCIDashboard_validateProject_validIdDoesNotThrowNullPointerException() {
        Project project = new Project();
        project.setId("1");
        when(projectService.getProjectById("1")).thenReturn(project);

        ForCIDashboard report = new ForCIDashboard();
        ReflectionTestUtils.setField(report, "projectStr", "1");

        Boolean valid = ReflectionTestUtils.invokeMethod(report, "validateProject");

        assertTrue(valid);
        verify(projectService).getProjectById("1");
    }

    @Test
    public void forCIDashboard_validateProject_zeroRejectedWithoutLookup() {
        ForCIDashboard report = new ForCIDashboard();
        ReflectionTestUtils.setField(report, "projectStr", "0");

        Boolean valid = ReflectionTestUtils.invokeMethod(report, "validateProject");

        assertFalse(valid);
        verify(projectService, never()).getProjectById(anyString());
    }

    @Test
    public void forCIDashboard_writeResultsToBuffer_emptyDataSourceDoesNotThrow() throws Exception {
        ForCIDashboard report = new ForCIDashboard();
        CSVColumnBuilder builder = mock(CSVColumnBuilder.class);
        when(builder.next()).thenReturn(false);
        ReflectionTestUtils.setField(report, "csvColumnBuilder", builder);

        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        report.writeResultsToBuffer(buffer);

        assertEquals(0, buffer.size());
    }

    @Test
    public void exportStudyProjectByDate_validateProject_zeroRejectedWithoutLookup() {
        ExportStudyProjectByDate report = new ExportStudyProjectByDate();
        ReflectionTestUtils.setField(report, "projectStr", "0");

        Boolean valid = ReflectionTestUtils.invokeMethod(report, "validateProject");

        assertFalse(valid);
        verify(projectService, never()).getProjectById(anyString());
    }

    @Test
    public void exportTrendsByDate_validateProject_zeroRejectedWithoutLookup() {
        ExportTrendsByDate report = new ExportTrendsByDate();
        ReflectionTestUtils.setField(report, "projectStr", "0");

        Boolean valid = ReflectionTestUtils.invokeMethod(report, "validateProject");

        assertFalse(valid);
        verify(projectService, never()).getProjectById(anyString());
    }
}
