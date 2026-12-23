package org.openelisglobal.interceptor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.dao.UserModuleService;
import org.openelisglobal.security.SecurityConfig;
import org.openelisglobal.systemmodule.service.SystemModuleUrlService;
import org.openelisglobal.userrole.service.UserRoleService;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.AntPathMatcher;

/**
 * springdoc paths (/v3/api-docs, /swagger-ui) have no SystemModuleUrl row and
 * are not "REST" paths for the interceptor, so only admins get through;
 * everyone else is redirected to /Home?access=denied (#2458).
 *
 * <p>
 * Extends the base class only so ConfigurationProperties
 * (permissions.agent=Role) is loaded.
 */
public class ModuleAuthenticationInterceptorApiDocsTest extends BaseWebContextSensitiveTest {

    private static final String API_DOCS = "/v3/api-docs/provider";
    private static final String SWAGGER_UI = "/swagger-ui/index.html";

    /** Every URL springdoc serves when the docs are enabled. */
    private static final List<String> DOCS_PATHS = List.of("/v3/api-docs", "/v3/api-docs/provider", "/v3/api-docs.yaml",
            "/v3/api-docs/swagger-config", "/swagger-ui.html", "/swagger-ui/index.html",
            "/swagger-ui/swagger-initializer.js");

    private ModuleAuthenticationInterceptor interceptor;
    private UserModuleService userModuleService;
    private SystemModuleUrlService systemModuleUrlService;

    @Before
    public void setUpInterceptor() {
        interceptor = new ModuleAuthenticationInterceptor();
        userModuleService = mock(UserModuleService.class);
        systemModuleUrlService = mock(SystemModuleUrlService.class);

        ReflectionTestUtils.setField(interceptor, "userModuleService", userModuleService);
        ReflectionTestUtils.setField(interceptor, "systemModuleUrlService", systemModuleUrlService);
        ReflectionTestUtils.setField(interceptor, "userRoleService", mock(UserRoleService.class));
    }

    @Test
    public void nonAdmin_isRedirectedFromApiDocs() throws Exception {
        assertDenied(API_DOCS);
    }

    @Test
    public void nonAdmin_isRedirectedFromSwaggerUi() throws Exception {
        assertDenied(SWAGGER_UI);
    }

    @Test
    public void nonAdmin_withoutHtmlAccept_receivesJson401FromApiDocs() throws Exception {
        MockHttpServletRequest request = request(API_DOCS);
        request.addHeader("Accept", "application/json");
        when(userModuleService.isUserAdmin(request)).thenReturn(false);
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertFalse(interceptor.preHandle(request, response, new Object()));
        assertNull(response.getRedirectedUrl());
        assertEquals(401, response.getStatus());
        assertEquals("application/json;charset=UTF-8", response.getContentType());
    }

    @Test
    public void admin_isAllowedToApiDocs() throws Exception {
        assertAllowed(API_DOCS);
    }

    @Test
    public void admin_isAllowedToSwaggerUi() throws Exception {
        assertAllowed(SWAGGER_UI);
    }

    /**
     * Login and the admin-only interceptor apply only while no SecurityConfig list
     * exempts the docs. AppConfig excludes these lists from the interceptor, and
     * SecurityConfig permits LOGIN_PAGES and RESOURCE_PAGES without login and gives
     * OPEN_PAGES its own chain. Adding e.g. "/swagger-ui/**" to any of them would
     * open the docs, and this test would fail.
     */
    @Test
    public void docsPaths_areNotExemptFromLoginOrTheInterceptor() {
        Map<String, String[]> exemptLists = Map.of("OPEN_PAGES", SecurityConfig.OPEN_PAGES, "LOGIN_PAGES",
                SecurityConfig.LOGIN_PAGES, "RESOURCE_PAGES", SecurityConfig.RESOURCE_PAGES, "AUTH_OPEN_PAGES",
                SecurityConfig.AUTH_OPEN_PAGES, "BRIDGE_INGRESS_PATHS", SecurityConfig.BRIDGE_INGRESS_PATHS,
                "MODULE_ASSET_PAGES", SecurityConfig.MODULE_ASSET_PAGES);
        AntPathMatcher matcher = new AntPathMatcher();

        exemptLists.forEach((listName, patterns) -> {
            for (String pattern : patterns) {
                for (String path : DOCS_PATHS) {
                    assertFalse(listName + " pattern " + pattern + " exempts " + path, matcher.match(pattern, path));
                }
            }
        });
    }

    private MockHttpServletRequest request(String path) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        // empty permission map, so userRoleService is never consulted
        request.getSession().setAttribute(IActionConstants.PERMITTED_ACTIONS_MAP, new HashSet<String>());
        // no SystemModuleUrl row exists for springdoc paths
        when(systemModuleUrlService.getByRequest(request)).thenReturn(Collections.emptyList());
        return request;
    }

    private void assertDenied(String path) throws Exception {
        MockHttpServletRequest request = request(path);
        request.addHeader("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
        when(userModuleService.isUserAdmin(request)).thenReturn(false);
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertFalse(interceptor.preHandle(request, response, new Object()));
        assertEquals("/Home?access=denied", response.getRedirectedUrl());
    }

    private void assertAllowed(String path) throws Exception {
        MockHttpServletRequest request = request(path);
        when(userModuleService.isUserAdmin(request)).thenReturn(true);
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertTrue(interceptor.preHandle(request, response, new Object()));
        assertNull(response.getRedirectedUrl());
    }
}
