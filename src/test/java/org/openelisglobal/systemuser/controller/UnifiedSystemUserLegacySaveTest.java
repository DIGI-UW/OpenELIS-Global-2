package org.openelisglobal.systemuser.controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.Date;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.validation.Errors;
import org.springframework.validation.ObjectError;

/**
 * OGC-1786: the legacy Add User page (Legacy Admin, /UnifiedSystemUser) had no
 * length check, so a login, first name or last name longer than its
 * 30-character column went on to the insert and answered a bare 500. It is now
 * refused on the page naming the limit, as the React form and its REST save
 * already do (OGC-1545).
 */
public class UnifiedSystemUserLegacySaveTest extends BaseWebContextSensitiveTest {

    private static final String PASSWORD = "Ogc1786Strong!pass";

    private MockHttpSession session;

    @Before
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/unified-system-user-lab-units.xml");
        session = buildAdminSession();
    }

    @Test
    public void aLoginLongerThanItsColumnIsRefusedNamingTheLimit() throws Exception {
        String login = "j".repeat(31);

        MvcResult result = mockMvc.perform(save(login, "Jane", "Roe")).andReturn();

        assertEquals(200, result.getResponse().getStatus());
        assertTrue(refusalCodes(result).toString(), refusalCodes(result).contains("errors.maxlength"));
        assertEquals(Integer.valueOf(0), jdbcTemplate
                .queryForObject("SELECT count(*) FROM clinlims.login_user WHERE login_name = ?", Integer.class, login));
    }

    @Test
    public void aLastNameLongerThanItsColumnIsRefusedNamingTheLimit() throws Exception {
        MvcResult result = mockMvc.perform(save("jlong", "Jane", "R".repeat(31))).andReturn();

        assertEquals(200, result.getResponse().getStatus());
        assertTrue(refusalCodes(result).toString(), refusalCodes(result).contains("errors.maxlength"));
        assertEquals(Integer.valueOf(0), jdbcTemplate
                .queryForObject("SELECT count(*) FROM clinlims.login_user WHERE login_name = 'jlong'", Integer.class));
    }

    @Test
    public void aLoginOfThirtyCharactersIsSaved() throws Exception {
        String login = "j".repeat(30);

        MvcResult result = mockMvc.perform(save(login, "Jane", "Roe")).andReturn();

        assertTrue(refusalCodes(result).toString(), refusalCodes(result).isEmpty());
        assertEquals(Integer.valueOf(1), jdbcTemplate
                .queryForObject("SELECT count(*) FROM clinlims.login_user WHERE login_name = ?", Integer.class, login));
    }

    private org.springframework.test.web.servlet.RequestBuilder save(String login, String firstName, String lastName) {
        return post("/UnifiedSystemUser").session(session).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("userLoginName", login).param("userFirstName", firstName).param("userLastName", lastName)
                .param("userPassword", PASSWORD).param("confirmPassword", PASSWORD).param("timeout", "30")
                .param("allowCopyUserRoles", "N").param("accountActive", "Y").param("accountLocked", "N")
                .param("accountDisabled", "N").param("testSectionId", "").param("expirationDate",
                        DateUtil.formatDateAsText(new Date(System.currentTimeMillis() + TimeUnit.DAYS.toMillis(365))));
    }

    private List<String> refusalCodes(MvcResult result) {
        Errors errors = (Errors) result.getRequest().getAttribute(Constants.REQUEST_ERRORS);
        if (errors == null) {
            return List.of();
        }
        assertNotNull(errors.getAllErrors());
        return errors.getAllErrors().stream().map(ObjectError::getCode).collect(Collectors.toList());
    }

    private MockHttpSession buildAdminSession() {
        UserDetails userDetails = User.withUsername("admin").password("N/A").authorities("ROLE_ADMIN").build();
        SecurityContext securityContext = new SecurityContextImpl();
        securityContext.setAuthentication(
                new UsernamePasswordAuthenticationToken(userDetails, "N/A", userDetails.getAuthorities()));
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(1);
        sessionData.setAdmin(true);
        MockHttpSession httpSession = new MockHttpSession();
        httpSession.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, securityContext);
        httpSession.setAttribute(IActionConstants.USER_SESSION_DATA, sessionData);
        return httpSession;
    }
}
