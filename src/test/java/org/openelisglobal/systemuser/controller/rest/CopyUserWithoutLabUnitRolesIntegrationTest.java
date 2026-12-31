package org.openelisglobal.systemuser.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;

/**
 * Adding a user with the permissions of one who has no row in
 * user_lab_unit_roles (#5846). Fixture:
 * {@code testdata/unified-system-user-lab-units.xml}.
 */
public class CopyUserWithoutLabUnitRolesIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String LOGIN = "copieduser";
    private static final int SOURCE_USER = 5;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private MockHttpSession session;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/unified-system-user-lab-units.xml");
        session = adminSession();
    }

    @Test
    public void theNewUserIsSavedOnceWithoutLabUnitRoles() throws Exception {
        assertEquals("the fixture user has no lab unit roles", 0,
                count("clinlims.user_lab_unit_roles WHERE system_user_id = " + SOURCE_USER));

        mockMvc.perform(post("/rest/UnifiedSystemUser").session(session).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(newUserCopying(SOURCE_USER)))).andExpect(status().isOk());

        assertEquals(1, count("clinlims.login_user WHERE login_name = '" + LOGIN + "'"));
        assertEquals(1, count("clinlims.system_user WHERE login_name = '" + LOGIN + "'"));
        assertEquals(0, count("clinlims.lab_unit_roles r JOIN clinlims.system_user u ON u.id = r.system_user_id"
                + " WHERE u.login_name = '" + LOGIN + "'"));
    }

    private int count(String fromClause) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM " + fromClause, Integer.class);
    }

    private Map<String, Object> newUserCopying(int sourceUserId) throws Exception {
        String json = mockMvc
                .perform(get("/rest/UnifiedSystemUser").session(session).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        Map<String, Object> form = objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {
        });
        form.keySet().removeIf(key -> List.of("globalRoles", "labUnitRoles", "testSections").contains(key));
        form.put("userLoginName", LOGIN);
        form.put("userFirstName", "Cora");
        form.put("userLastName", "Copy");
        form.put("userPassword", "Copy5846Strong!pass");
        form.put("confirmPassword", "Copy5846Strong!pass");
        form.put("timeout", "30");
        form.put("allowCopyUserRoles", "Y");
        form.put("systemUserIdToCopy", String.valueOf(sourceUserId));
        return form;
    }

    private MockHttpSession adminSession() {
        UserDetails admin = User.withUsername("admin").password("N/A").authorities("ROLE_ADMIN").build();
        UserSessionData userData = new UserSessionData();
        userData.setSytemUserId(1);
        userData.setAdmin(true);
        MockHttpSession httpSession = new MockHttpSession();
        httpSession.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                new SecurityContextImpl(new UsernamePasswordAuthenticationToken(admin, "N/A", admin.getAuthorities())));
        httpSession.setAttribute(IActionConstants.USER_SESSION_DATA, userData);
        return httpSession;
    }
}
