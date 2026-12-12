package org.openelisglobal.common.rest.provider;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.dataexchange.service.order.ElectronicOrderLabUnitScope;
import org.openelisglobal.dataexchange.service.order.ElectronicOrderService;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.reportqueue.service.ReportQueueService;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.systemuser.service.UserService;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.userrole.service.UserRoleService;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@RunWith(MockitoJUnitRunner.class)
public class PatientDashBoardProviderTest {

    private static final String USER_ID = "1";
    private static final String FINALIZED = "10";
    private static final String REJECTED = "11";
    private static final String SECTION = "20";
    private static final String OTHER_SECTION = "21";

    private static Object previousFactory;
    private static Object previousMessages;

    @Mock
    private AnalysisService analysisService;
    @Mock
    private IStatusService statusService;
    @Mock
    private ElectronicOrderService electronicOrderService;
    @Mock
    private ElectronicOrderLabUnitScope electronicOrderLabUnitScope;
    @Mock
    private ReportQueueService reportQueueService;
    @Mock
    private UserService userService;
    @Mock
    private TestSectionService testSectionService;
    @Mock
    private UserRoleService userRoleService;
    @InjectMocks
    private PatientDashBoardProvider provider;

    private MockMvc mockMvc;
    private UserSessionData sessionData;

    @BeforeClass
    public static void configureDateFormatting() {
        previousFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        previousMessages = ReflectionTestUtils.getField(MessageUtil.class, "instance");
        DefaultConfigurationProperties properties = mock(DefaultConfigurationProperties.class);
        // DateUtil reads this setting only on class initialization.
        lenient().when(properties.getPropertyValue(Property.AmbiguousDateHolder)).thenReturn("x");
        when(properties.getPropertyValue(Property.DEFAULT_DATE_LOCALE)).thenReturn("en-US");
        AutowireCapableBeanFactory factory = mock(AutowireCapableBeanFactory.class);
        when(factory.getBean(DefaultConfigurationProperties.class)).thenReturn(properties);
        ReflectionTestUtils.setField(SpringContext.class, "factory", factory);

        StaticMessageSource messages = new StaticMessageSource();
        messages.addMessage("date.format.formatKey", Locale.US, "MM/dd/yyyy");
        MessageUtil.setMessageSource(messages);
    }

    @AfterClass
    public static void restoreDateFormatting() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
        ReflectionTestUtils.setField(MessageUtil.class, "instance", previousMessages);
    }

    @Before
    public void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(provider).build();
        sessionData = new UserSessionData();
        sessionData.setSytemUserId(Integer.parseInt(USER_ID));
    }

    @Test
    public void tilesReuseFinalizedAnalysesAndPreserveScopedCounts() throws Exception {
        when(userService.getUserTestSections(USER_ID, null)).thenReturn(List.of(new IdValuePair(SECTION, "Chemistry")));
        when(statusService.getStatusID(AnalysisStatus.Finalized)).thenReturn(FINALIZED);
        List<Analysis> finalizedAnalyses = List.of(analysis(SECTION, 12, 96), analysis(SECTION, 14, 97),
                analysis(OTHER_SECTION, 24, 100));
        when(analysisService.getAnalysesCompletedOnByStatusId(any(Date.class), eq(FINALIZED)))
                .thenReturn(finalizedAnalyses);
        when(analysisService.getCountOfAnalysisCompletedOnByStatusIdAndTestSections(any(Date.class),
                eq(List.of(FINALIZED)), eq(List.of(SECTION)))).thenReturn(2);
        when(reportQueueService.unprintedCount(USER_ID)).thenReturn(7L);
        when(electronicOrderLabUnitScope.restrictToUserLabUnits(anyList(), eq(USER_ID))).thenReturn(List.of());

        mockMvc.perform(get("/rest/home-dashboard/metrics").requestAttr(IActionConstants.USER_SESSION_DATA, sessionData))
                .andExpect(status().isOk()).andExpect(jsonPath("$.averageTurnAroudTime").value(98))
                .andExpect(jsonPath("$.delayedTurnAround").value(1)).andExpect(jsonPath("$.ordersCompletedToday").value(2))
                .andExpect(jsonPath("$.unPritendResults").value(7));

        verify(analysisService).getAnalysesCompletedOnByStatusId(any(Date.class), any());
    }

    @Test
    public void turnaroundMetricsReuseFinalizedAnalysesAndRoundAverages() throws Exception {
        when(statusService.getStatusID(AnalysisStatus.Finalized)).thenReturn(FINALIZED);
        when(statusService.getStatusID(AnalysisStatus.SampleRejected)).thenReturn(REJECTED);
        List<Analysis> finalizedAnalyses = List.of(analysis(SECTION, 12, 96), analysis(SECTION, 14, 99));
        List<Analysis> resultEnteredAnalyses = List.of(analysis(SECTION, 4, 96), analysis(SECTION, 7, 99));
        when(analysisService.getAnalysesCompletedOnByStatusId(any(Date.class), eq(FINALIZED)))
                .thenReturn(finalizedAnalyses);
        when(analysisService.getAnalysesResultEnteredOnExcludedByStatusId(any(Date.class), eq(Set.of(REJECTED))))
                .thenReturn(resultEnteredAnalyses);

        mockMvc.perform(get("/rest/home-dashboard/turn-around-time-metrics")).andExpect(status().isOk())
                .andExpect(jsonPath("$.receptionToResult").value(6)).andExpect(jsonPath("$.receptionToValidation").value(98))
                .andExpect(jsonPath("$.resultToValidation").value(85));

        verify(analysisService).getAnalysesCompletedOnByStatusId(any(Date.class), any());
    }

    @Test
    public void ordersInProgressDoNotFetchFinalizedAnalyses() throws Exception {
        when(statusService.getStatusID(AnalysisStatus.NotStarted)).thenReturn("12");

        mockMvc.perform(get("/rest/home-dashboard/ORDERS_IN_PROGRESS")
                .requestAttr(IActionConstants.USER_SESSION_DATA, sessionData)).andExpect(status().isOk())
                .andExpect(jsonPath("$.displayItems.length()").value(0));

        verify(analysisService).getCollectedAnalysesForStatusIdExcludingQc("12");
        verify(analysisService, never()).getAnalysesCompletedOnByStatusId(any(), any());
    }

    private Analysis analysis(String sectionId, long hoursToResult, long hoursToValidation) {
        Instant received = Instant.parse("2026-01-01T00:00:00Z");
        TestSection section = new TestSection();
        section.setId(sectionId);
        Analysis analysis = new Analysis();
        analysis.setTestSection(section);
        analysis.setStartedDate(Timestamp.from(received));
        analysis.setCompletedDate(Timestamp.from(received.plus(hoursToResult, ChronoUnit.HOURS)));
        analysis.setReleasedDate(Timestamp.from(received.plus(hoursToValidation, ChronoUnit.HOURS)));
        return analysis;
    }
}
