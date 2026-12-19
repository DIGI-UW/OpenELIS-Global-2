package org.openelisglobal.resultvalidation;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.config.ControllerSetup;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.microbiology.dao.MicroCaseAnalysisDAO;
import org.openelisglobal.microbiology.dao.MicroCaseDAO;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.microbiology.service.MicroCaseService;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.microbiology.valueholder.MicroCaseAnalysis;
import org.openelisglobal.microbiology.valueholder.MicroCaseRole;
import org.openelisglobal.resultvalidation.controller.rest.AccessionValidationRestController;
import org.openelisglobal.resultvalidation.util.ResultsValidationUtility;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class AccessionValidationMicrobiologyCultureTest extends BaseWebContextSensitiveTest {

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private AnalysisService analysisService;

    @Autowired
    private UserService userService;

    @Autowired
    private SystemUserService systemUserService;

    @Autowired
    private MicrobiologyTestFixtures fixtures;

    @Autowired
    private MicroCaseService caseService;

    @Autowired
    private MicroCaseDAO caseDAO;

    @Autowired
    private MicroCaseAnalysisDAO caseAnalysisDAO;

    @Autowired
    private ResultsValidationUtility validationRows;

    @Autowired
    private AccessionValidationRestController controller;

    private MockMvc appMvc;
    private MockHttpSession session;

    @Before
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/validation-review-panel.xml");
        authenticateAs("testUser");
        userService.saveUserLabUnitRoles(systemUserService.get("1"), Map.of("AllLabUnits", Set.of("9400")), "1");
        MicroCase microCase = caseService.createOrGetCase("100", fixtures.createMethodId(), "1");
        MicroCaseAnalysis link = new MicroCaseAnalysis();
        link.setCaseId(microCase.getId());
        link.setAnalysisId("100");
        link.setCaseRole(MicroCaseRole.CULTURE);
        link.setPlacement("INITIAL");
        caseAnalysisDAO.insert(link);
        MicroCase persisted = caseDAO.getForUpdate(microCase.getId());
        persisted.setLabUnitId("1");
        caseDAO.update(persisted);
        entityManager.flush();
        entityManager.clear();
        session = validatorSession();
        appMvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new ControllerSetup()).build();
    }

    private MockHttpSession validatorSession() {
        UserDetails userDetails = User.withUsername("testUser").password("N/A")
                .authorities("ROLE_ADMIN", "ROLE_VALIDATION").build();
        SecurityContext securityContext = new SecurityContextImpl();
        securityContext.setAuthentication(
                new UsernamePasswordAuthenticationToken(userDetails, "N/A", userDetails.getAuthorities()));
        UserSessionData userSessionData = new UserSessionData();
        userSessionData.setSytemUserId(1);
        MockHttpSession httpSession = new MockHttpSession();
        httpSession.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, securityContext);
        httpSession.setAttribute(IActionConstants.USER_SESSION_DATA, userSessionData);
        return httpSession;
    }

    @Test
    public void theValidationListLeavesOutTheCultureTestOfAnOpenCase() {
        var rows = validationRows
                .getGroupedTestsForAnalysisList(List.of(analysisService.get("100"), analysisService.get("102")), true);

        assertEquals(List.of("102"), rows.stream().map(row -> row.getAnalysis().getId()).distinct().toList());
    }

    @Test
    public void releasingTheCultureTestOfAnOpenCaseIsRefused() throws Exception {
        long current = analysisService.get("100").getLastupdated().getTime();

        appMvc.perform(post("/rest/AccessionValidation/analysis/100/release").session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"analysisId\":\"100\",\"accessionNumber\":\"VAL-RP-001\",\"resultId\":\"100\","
                        + "\"testId\":\"1\",\"resultType\":\"N\",\"result\":\"10.5\",\"analysisLastupdated\":\""
                        + current + "\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("MICROBIOLOGY_CASE_LOCKED"))
                .andExpect(jsonPath("$.message").value("RESULTED_IN_CASE"));
    }
}
