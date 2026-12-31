package org.openelisglobal.notifications.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.verifyZeroInteractions;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.analysis.service.AnalysisAnchorService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.notifications.entity.Notification;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.OrderPriority;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.systemuser.service.UserService;
import org.openelisglobal.test.valueholder.TestSection;
import org.springframework.context.MessageSource;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Who is told about a STAT order or a STAT result, and what each notice says.
 * Carries the issue #4862 regression (entries never carry over between
 * recipients) and the message spacing cases from the controller tests this
 * service replaced.
 */
@RunWith(MockitoJUnitRunner.class)
public class StatPriorityNotificationServiceImplTest {

    private static final String RESULT_PREFIX = "STAT priority Test Results have been created for Tests :";
    private static final String ORDER_PREFIX = "STAT priority Order with Lab Number LAB-101 has been Created for Tests : ";

    @Mock
    private SampleService sampleService;
    @Mock
    private UserService userService;
    @Mock
    private AnalysisAnchorService analysisAnchorService;
    @Mock
    private HeaderNotificationService headerNotificationService;
    @Mock
    private MessageSource messageSource;
    @Mock
    private ResultService resultService;

    @InjectMocks
    private StatPriorityNotificationServiceImpl service;

    private Object previousMessageUtil;

    private static int nextId = 1;

    @Before
    public void setUp() {
        previousMessageUtil = ReflectionTestUtils.getField(MessageUtil.class, "instance");
        MessageUtil.setMessageSource(messageSource);
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(MessageUtil.class, "instance", previousMessageUtil);
    }

    @Test
    public void statResults_eachValidatorIsToldOnlyAboutTheirOwnUnits() {
        Analysis bloodCount = analysis("Full Blood Count", "10");
        Analysis liverPanel = analysis("Liver Function Test", "20");
        stat(bloodCount, "LAB-101");
        stat(liverPanel, "LAB-102");
        resultMessage(RESULT_PREFIX);
        when(userService.getActiveUserIdsWithRoleForLabUnit("10", Constants.ROLE_VALIDATION))
                .thenReturn(Arrays.asList("user1", "user3"));
        when(userService.getActiveUserIdsWithRoleForLabUnit("20", Constants.ROLE_VALIDATION))
                .thenReturn(Arrays.asList("user2", "user3"));

        service.notifyStatResults(Arrays.asList(newResult(bloodCount), newResult(liverPanel)));

        verify(headerNotificationService).notifyUser("user1", RESULT_PREFIX + " LAB-101 - Full Blood Count");
        verify(headerNotificationService).notifyUser("user2", RESULT_PREFIX + " LAB-102 - Liver Function Test");
        verify(headerNotificationService).notifyUser("user3",
                RESULT_PREFIX + " LAB-101 - Full Blood Count, LAB-102 - Liver Function Test");
        verifyNoMoreInteractions(headerNotificationService);
    }

    @Test
    public void statResults_aMessageThatAlreadyEndsInASpaceIsNotDoubleSpaced() {
        Analysis bloodCount = analysis("Full Blood Count", "10");
        stat(bloodCount, "LAB-101");
        resultMessage(RESULT_PREFIX + " ");
        when(userService.getActiveUserIdsWithRoleForLabUnit("10", Constants.ROLE_VALIDATION))
                .thenReturn(Collections.singletonList("user1"));

        service.notifyStatResults(Collections.singletonList(newResult(bloodCount)));

        verify(headerNotificationService).notifyUser("user1", RESULT_PREFIX + " LAB-101 - Full Blood Count");
    }

    @Test
    public void statResults_entriesThatDoNotFitAreCountedNotCut() {
        List<Result> results = new ArrayList<>();
        List<String> entries = new ArrayList<>();
        for (int n = 0; n < 12; n++) {
            Analysis analysis = analysis("Hemoglobin Electrophoresis " + n, "10");
            stat(analysis, "LAB-" + (100 + n));
            results.add(newResult(analysis));
            entries.add("LAB-" + (100 + n) + " - Hemoglobin Electrophoresis " + n);
        }
        resultMessage(RESULT_PREFIX);
        when(messageSource.getMessage(eq("notification.list.more"), any(), any(), any()))
                .thenAnswer(call -> "and " + ((Object[]) call.getArgument(1))[0] + " more");
        when(userService.getActiveUserIdsWithRoleForLabUnit("10", Constants.ROLE_VALIDATION))
                .thenReturn(Collections.singletonList("user1"));

        service.notifyStatResults(results);

        ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
        verify(headerNotificationService).notifyUser(eq("user1"), message.capture());
        String text = message.getValue();
        assertTrue(text, text.length() <= Notification.MESSAGE_LENGTH);
        Matcher parts = Pattern.compile(Pattern.quote(RESULT_PREFIX) + " (.+) and (\\d+) more").matcher(text);
        assertTrue(text, parts.matches());
        List<String> named = Arrays.asList(parts.group(1).split(", "));
        assertEquals(entries.subList(0, named.size()), named);
        assertEquals(entries.size() - named.size(), Integer.parseInt(parts.group(2)));
    }

    @Test
    public void statResults_routineResultsAreLeftOut() {
        Analysis statCount = analysis("Full Blood Count", "10");
        Analysis routinePanel = withId(mock(Analysis.class));
        stat(statCount, "LAB-101");
        Sample routine = mock(Sample.class);
        when(routine.getPriority()).thenReturn(OrderPriority.ROUTINE);
        when(analysisAnchorService.resolveSample(routinePanel)).thenReturn(routine);
        resultMessage(RESULT_PREFIX);
        when(userService.getActiveUserIdsWithRoleForLabUnit("10", Constants.ROLE_VALIDATION))
                .thenReturn(Collections.singletonList("user1"));

        service.notifyStatResults(Arrays.asList(newResult(statCount), newResult(routinePanel)));

        verify(headerNotificationService).notifyUser("user1", RESULT_PREFIX + " LAB-101 - Full Blood Count");
        verifyNoMoreInteractions(headerNotificationService);
    }

    @Test
    public void statResults_onlyRoutineResultsTellNoOne() {
        Analysis routinePanel = withId(mock(Analysis.class));
        Sample routine = mock(Sample.class);
        when(routine.getPriority()).thenReturn(OrderPriority.ROUTINE);
        when(analysisAnchorService.resolveSample(routinePanel)).thenReturn(routine);

        service.notifyStatResults(Collections.singletonList(newResult(routinePanel)));

        verifyZeroInteractions(userService, headerNotificationService);
    }

    @Test
    public void statResults_nothingToSayForAnEmptyOrMissingList() {
        service.notifyStatResults(null);
        service.notifyStatResults(Collections.emptyList());

        verifyZeroInteractions(analysisAnchorService, userService, headerNotificationService);
    }

    @Test
    public void statResults_recipientsAreLookedUpOncePerUnit() {
        Analysis bloodCount = analysis("Full Blood Count", "10");
        Analysis haemoglobin = analysis("Haemoglobin", "10");
        stat(bloodCount, "LAB-101");
        stat(haemoglobin, "LAB-101");
        resultMessage(RESULT_PREFIX);
        when(userService.getActiveUserIdsWithRoleForLabUnit("10", Constants.ROLE_VALIDATION))
                .thenReturn(Collections.singletonList("user1"));

        service.notifyStatResults(Arrays.asList(newResult(bloodCount), newResult(haemoglobin)));

        verify(userService, times(1)).getActiveUserIdsWithRoleForLabUnit("10", Constants.ROLE_VALIDATION);
        verify(headerNotificationService).notifyUser("user1",
                RESULT_PREFIX + " LAB-101 - Full Blood Count, LAB-101 - Haemoglobin");
    }

    @Test
    public void statResults_anAnalysisWithNoUnitIsFiledUnderItsTestsUnit() {
        Analysis bloodCount = withId(mock(Analysis.class));
        org.openelisglobal.test.valueholder.Test test = mock(org.openelisglobal.test.valueholder.Test.class);
        when(test.getLocalizedName()).thenReturn("Full Blood Count");
        when(test.getTestSection()).thenReturn(section("30"));
        when(bloodCount.getTest()).thenReturn(test);
        stat(bloodCount, "LAB-101");
        resultMessage(RESULT_PREFIX);
        when(userService.getActiveUserIdsWithRoleForLabUnit("30", Constants.ROLE_VALIDATION))
                .thenReturn(Collections.singletonList("user1"));

        service.notifyStatResults(Collections.singletonList(newResult(bloodCount)));

        verify(headerNotificationService).notifyUser("user1", RESULT_PREFIX + " LAB-101 - Full Blood Count");
    }

    @Test
    public void statResults_oneRecipientWhoCannotBeToldDoesNotStopTheOthers() {
        Analysis bloodCount = analysis("Full Blood Count", "10");
        stat(bloodCount, "LAB-101");
        resultMessage(RESULT_PREFIX);
        when(userService.getActiveUserIdsWithRoleForLabUnit("10", Constants.ROLE_VALIDATION))
                .thenReturn(Arrays.asList("user1", "user2"));
        doThrow(new IllegalStateException("no such user")).when(headerNotificationService).notifyUser(eq("user1"),
                anyString());

        service.notifyStatResults(Collections.singletonList(newResult(bloodCount)));

        verify(headerNotificationService).notifyUser("user2", RESULT_PREFIX + " LAB-101 - Full Blood Count");
    }

    @Test
    public void statResults_aLaterPartOfATestThatAlreadyHadAResultTellsNoOne() {
        Analysis viralLoad = analysis("HIV-1 Viral Load", "10");
        stat(viralLoad, "LAB-101");
        Result firstPart = mock(Result.class);
        when(firstPart.getId()).thenReturn("earlier");
        when(firstPart.getValue()).thenReturn("1200");
        Result laterPart = newResult(viralLoad);
        when(resultService.getResultsByAnalysis(viralLoad)).thenReturn(Arrays.asList(firstPart, laterPart));

        service.notifyStatResults(Collections.singletonList(laterPart));

        verifyZeroInteractions(userService, headerNotificationService);
    }

    @Test
    public void statResults_anEarlierPartWithNoValueDoesNotCountAsAResult() {
        Analysis viralLoad = analysis("HIV-1 Viral Load", "10");
        stat(viralLoad, "LAB-101");
        resultMessage(RESULT_PREFIX);
        Result blankPart = mock(Result.class);
        when(blankPart.getValue()).thenReturn(" ");
        Result laterPart = newResult(viralLoad);
        when(resultService.getResultsByAnalysis(viralLoad)).thenReturn(Arrays.asList(blankPart, laterPart));
        when(userService.getActiveUserIdsWithRoleForLabUnit("10", Constants.ROLE_VALIDATION))
                .thenReturn(Collections.singletonList("user1"));

        service.notifyStatResults(Collections.singletonList(laterPart));

        verify(headerNotificationService).notifyUser("user1", RESULT_PREFIX + " LAB-101 - HIV-1 Viral Load");
    }

    @Test
    public void statResults_partsSavedTogetherNameTheirTestOnce() {
        Analysis viralLoad = analysis("HIV-1 Viral Load", "10");
        stat(viralLoad, "LAB-101");
        resultMessage(RESULT_PREFIX);
        Result copies = newResult(viralLoad);
        Result logValue = newResult(viralLoad);
        when(userService.getActiveUserIdsWithRoleForLabUnit("10", Constants.ROLE_VALIDATION))
                .thenReturn(Collections.singletonList("user1"));

        service.notifyStatResults(Arrays.asList(copies, logValue));

        verify(headerNotificationService).notifyUser("user1", RESULT_PREFIX + " LAB-101 - HIV-1 Viral Load");
        verifyNoMoreInteractions(headerNotificationService);
    }

    @Test
    public void statOrder_eachResultsUserIsToldAboutTheirOwnUnitsTests() {
        Sample sample = mock(Sample.class);
        when(sample.getPriority()).thenReturn(OrderPriority.STAT);
        when(sampleService.getSampleByAccessionNumber("LAB-101")).thenReturn(sample);
        List<Analysis> analyses = Arrays.asList(analysis("Full Blood Count", "10"),
                analysis("Liver Function Test", "20"));
        when(sampleService.getAnalysis(sample)).thenReturn(analyses);
        when(messageSource.getMessage(eq("notification.order.stat"), any(), any(), any())).thenReturn(ORDER_PREFIX);
        when(userService.getActiveUserIdsWithRoleForLabUnit("10", Constants.ROLE_RESULTS))
                .thenReturn(Arrays.asList("user1", "user3"));
        when(userService.getActiveUserIdsWithRoleForLabUnit("20", Constants.ROLE_RESULTS))
                .thenReturn(Collections.singletonList("user3"));

        service.notifyStatOrder("LAB-101");

        verify(headerNotificationService).notifyUser("user1", ORDER_PREFIX + "Full Blood Count");
        verify(headerNotificationService).notifyUser("user3", ORDER_PREFIX + "Full Blood Count, Liver Function Test");
        verifyNoMoreInteractions(headerNotificationService);
    }

    @Test
    public void statOrder_aRoutineOrderTellsNoOne() {
        Sample sample = mock(Sample.class);
        when(sample.getPriority()).thenReturn(OrderPriority.ROUTINE);
        when(sampleService.getSampleByAccessionNumber("LAB-101")).thenReturn(sample);

        service.notifyStatOrder("LAB-101");

        verify(sampleService, never()).getAnalysis(any());
        verifyZeroInteractions(userService, headerNotificationService);
    }

    @Test
    public void statOrder_anUnknownOrMissingLabNumberTellsNoOne() {
        service.notifyStatOrder(null);
        service.notifyStatOrder("LAB-404");

        verifyZeroInteractions(userService, headerNotificationService);
    }

    private void stat(Analysis analysis, String accessionNumber) {
        Sample sample = mock(Sample.class);
        when(sample.getPriority()).thenReturn(OrderPriority.STAT);
        when(sample.getAccessionNumber()).thenReturn(accessionNumber);
        when(analysisAnchorService.resolveSample(analysis)).thenReturn(sample);
    }

    private void resultMessage(String message) {
        when(messageSource.getMessage(eq("notification.result.stat"), any(), any(), any())).thenReturn(message);
    }

    /** A result this save created, so not yet one the analysis held before. */
    private static Result newResult(Analysis analysis) {
        Result result = mock(Result.class);
        when(result.getAnalysis()).thenReturn(analysis);
        when(result.getId()).thenReturn("new" + nextId++);
        return result;
    }

    private static Analysis withId(Analysis analysis) {
        lenient().when(analysis.getId()).thenReturn(String.valueOf(nextId++));
        return analysis;
    }

    private static Analysis analysis(String testName, String unitId) {
        Analysis analysis = withId(mock(Analysis.class));
        org.openelisglobal.test.valueholder.Test test = mock(org.openelisglobal.test.valueholder.Test.class);
        when(test.getLocalizedName()).thenReturn(testName);
        when(analysis.getTest()).thenReturn(test);
        when(analysis.getTestSection()).thenReturn(section(unitId));
        return analysis;
    }

    private static TestSection section(String id) {
        TestSection section = new TestSection();
        section.setId(id);
        return section;
    }
}
