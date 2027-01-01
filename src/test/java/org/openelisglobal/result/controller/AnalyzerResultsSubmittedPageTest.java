package org.openelisglobal.result.controller;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.withSettings;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.openelisglobal.analyzerresults.action.AnalyzerResultsPaging;
import org.openelisglobal.analyzerresults.action.beanitems.AnalyzerResultItem;
import org.openelisglobal.analyzerresults.service.AnalyzerResultsAcceptService;
import org.openelisglobal.common.paging.PagingProperties;
import org.openelisglobal.result.form.AnalyzerResultsForm;
import org.openelisglobal.result.service.ResultEntryAcknowledgementService;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.testalertrule.service.TestAlertEvaluationService;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * A save acts on the rows of the page that was submitted, and on nothing else.
 *
 * <p>
 * The analyzer review keeps every page in the session, and the matched groups
 * are pre-ticked on all of them when the list loads. Saving one page used to
 * hand the rows of every page to the accept service, so results a reviewer
 * never opened entered the record. This pins the save to the submitted page.
 */
public class AnalyzerResultsSubmittedPageTest {

    private AnalyzerResultsController controller;
    private AnalyzerResultsAcceptService acceptService;
    private HttpServletRequest request;
    private HttpServletResponse response;

    @Before
    public void setUp() throws Exception {
        ApplicationContext context = mock(ApplicationContext.class);
        AutowireCapableBeanFactory factory = mock(AutowireCapableBeanFactory.class);
        when(context.getAutowireCapableBeanFactory()).thenReturn(factory);

        PagingProperties pagingProperties = new PagingProperties();
        // One row per page, so two orders land on two pages.
        pagingProperties.setResultsPageSize(1);
        when(factory.getBean(any(Class.class))).thenAnswer(invocation -> {
            Class<?> wanted = invocation.getArgument(0);
            if (wanted == PagingProperties.class) {
                return pagingProperties;
            }
            return mock(wanted);
        });
        new SpringContext().setApplicationContext(context);

        acceptService = mock(AnalyzerResultsAcceptService.class);
        when(acceptService.acceptAndPersist(anyList(), any(), anyList())).thenReturn(List.of());
        when(acceptService.stillInReview(anyList())).thenReturn(Map.of());

        ResultEntryAcknowledgementService acknowledgementService = mock(ResultEntryAcknowledgementService.class);
        when(acknowledgementService.alertsForAnalyzerItems(anyList())).thenReturn(List.of());

        // Mockito builds the instance without running the constructor, so the
        // controller's static helpers (which want a live Spring context) stay out of
        // the way; the method under test then runs for real.
        controller = mock(AnalyzerResultsController.class,
                withSettings().defaultAnswer(CALLS_REAL_METHODS));
        ReflectionTestUtils.setField(controller, "acceptService", acceptService);
        ReflectionTestUtils.setField(controller, "acknowledgementService", acknowledgementService);
        ReflectionTestUtils.setField(controller, "testAlertEvaluationService", mock(TestAlertEvaluationService.class));

        Map<String, Object> attributes = new HashMap<>();
        HttpSession session = mock(HttpSession.class);
        when(session.getAttribute(anyString())).thenAnswer(invocation -> attributes.get(invocation.getArgument(0)));
        doAnswer(invocation -> attributes.put(invocation.getArgument(0), invocation.getArgument(1))).when(session)
                .setAttribute(anyString(), any());
        doAnswer(invocation -> {
            attributes.remove(invocation.getArgument(0));
            return null;
        }).when(session).removeAttribute(anyString());

        request = mock(HttpServletRequest.class);
        when(request.getSession()).thenReturn(session);
        when(request.getSession(anyBoolean())).thenReturn(session);
        when(request.getAttribute(anyString())).thenReturn(null);

        response = mock(HttpServletResponse.class);
        when(response.getWriter()).thenReturn(new PrintWriter(new StringWriter()));
    }

    @Test
    public void aSaveActsOnTheSubmittedPageOnly() throws Exception {
        AnalyzerResultItem first = ticked("1", 1);
        AnalyzerResultItem second = ticked("2", 2);
        AnalyzerResultItem third = ticked("3", 3);

        AnalyzerResultsForm form = new AnalyzerResultsForm();
        AnalyzerResultsPaging paging = new AnalyzerResultsPaging();
        // Load both pages the way the review page does: page one is shown, and every
        // matched group on every page is ticked.
        paging.setDatabaseResults(request, form, new ArrayList<>(List.of(first, second, third)));

        controller.showRestAnalyzerResultsSave(request, response, form);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<AnalyzerResultItem>> saved = ArgumentCaptor.forClass(List.class);
        verify(acceptService).acceptAndPersist(saved.capture(), any(), anyList());

        List<String> savedIds = saved.getValue().stream().map(AnalyzerResultItem::getId).toList();
        assertEquals("the save must carry the submitted page and nothing else", List.of("1", "2"), savedIds);
    }

    private static AnalyzerResultItem ticked(String id, int sampleGroupingNumber) {
        AnalyzerResultItem item = new AnalyzerResultItem();
        item.setId(id);
        item.setSampleGroupingNumber(sampleGroupingNumber);
        item.setAccessionNumber("ACC-" + id);
        item.setIsAccepted(true);
        return item;
    }
}
