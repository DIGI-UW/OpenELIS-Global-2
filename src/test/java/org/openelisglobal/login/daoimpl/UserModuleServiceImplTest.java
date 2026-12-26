package org.openelisglobal.login.daoimpl;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;

@RunWith(MockitoJUnitRunner.class)
public class UserModuleServiceImplTest {

    @Mock
    private HttpServletRequest request;

    @Mock
    private HttpSession session;
    

    @InjectMocks
    private UserModuleServiceImpl userModuleService;

    @Test
    public void isSessionExpired_shouldReturnTrueWhenSessionIsNull() {
        when(request.getSession(false)).thenReturn(null);

        assertTrue(userModuleService.isSessionExpired(request));
    }

    @Test
    public void isSessionExpired_shouldReturnTrueWhenUserSessionDataIsNull() {
        when(request.getSession(false)).thenReturn(session);
        when(session.getAttribute(IActionConstants.USER_SESSION_DATA)).thenReturn(null);

        assertTrue(userModuleService.isSessionExpired(request));
    }

    @Test
    public void isSessionExpired_shouldReturnFalseWhenUserSessionDataExists() {
        when(request.getSession(false)).thenReturn(session);
        when(session.getAttribute(IActionConstants.USER_SESSION_DATA)).thenReturn(new UserSessionData());

        assertFalse(userModuleService.isSessionExpired(request));
    }
}