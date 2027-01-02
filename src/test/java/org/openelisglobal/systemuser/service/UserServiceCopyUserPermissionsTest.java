package org.openelisglobal.systemuser.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.login.service.LoginUserService;
import org.openelisglobal.login.valueholder.LoginUser;
import org.openelisglobal.role.service.RoleService;
import org.openelisglobal.role.valueholder.Role;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.openelisglobal.userrole.service.UserRoleService;
import org.openelisglobal.userrole.valueholder.LabUnitRoleMap;
import org.openelisglobal.userrole.valueholder.UserLabUnitRoles;
import org.openelisglobal.userrole.valueholder.UserRole;
import org.springframework.test.util.ReflectionTestUtils;

@RunWith(MockitoJUnitRunner.class)
public class UserServiceCopyUserPermissionsTest {

    @Mock
    private LoginUserService loginService;
    @Mock
    private UserRoleService userRoleService;
    @Mock
    private SystemUserService systemUserService;
    @Mock
    private RoleService roleService;
    @Mock
    private EntityManager entityManager;

    private UserServiceImpl userService;

    @Before
    public void setUp() {
        userService = new UserServiceImpl();
        ReflectionTestUtils.setField(userService, "loginService", loginService);
        ReflectionTestUtils.setField(userService, "userRoleService", userRoleService);
        ReflectionTestUtils.setField(userService, "systemUserService", systemUserService);
        ReflectionTestUtils.setField(userService, "roleService", roleService);
        ReflectionTestUtils.setField(userService, "entityManager", entityManager);

        Query lockQuery = mock(Query.class);
        when(entityManager.createNativeQuery(anyString())).thenReturn(lockQuery);
        when(lockQuery.setParameter(anyString(), any())).thenReturn(lockQuery);

        Role globalGroup = new Role();
        globalGroup.setId("1");
        Role globalRole = new Role();
        globalRole.setId("10");
        globalRole.setGroupingParent("1");
        Role labUnitRole = new Role();
        labUnitRole.setId("20");
        labUnitRole.setGroupingParent("2");
        when(roleService.getRoleByName(Constants.GLOBAL_ROLES_GROUP)).thenReturn(globalGroup);
        when(roleService.getAllActiveRoles()).thenReturn(List.of(globalRole, labUnitRole));

        doAnswer(invocation -> {
            LoginUser lu = invocation.getArgument(0);
            lu.setId(101);
            return 101;
        }).when(loginService).insert(any(LoginUser.class));
        doAnswer(invocation -> {
            SystemUser su = invocation.getArgument(0);
            su.setId("42");
            return "42";
        }).when(systemUserService).insert(any(SystemUser.class));
    }

    @Test
    public void copyPermissions_succeedsWithNoLabUnitRoles_whenSourceUserHasNoLabUnitRolesRow() {
        when(userRoleService.getRoleIdsForUser("77")).thenReturn(List.of("10", "20"));
        when(userRoleService.getUserLabUnitRoles("77")).thenReturn(null);
        when(userRoleService.getUserLabUnitRoles("42")).thenReturn(null);

        LoginUser loginUser = newLoginUser("jcopied");
        SystemUser systemUser = newSystemUser("jcopied");

        userService.updateLoginUserFromCopiedUser(loginUser, true, systemUser, true, "77", "1");

        verify(loginService).insert(loginUser);
        verify(systemUserService).insert(systemUser);

        ArgumentCaptor<UserRole> userRoleCaptor = ArgumentCaptor.forClass(UserRole.class);
        verify(userRoleService).insert(userRoleCaptor.capture());
        assertEquals("10", userRoleCaptor.getValue().getRoleId());

        ArgumentCaptor<UserLabUnitRoles> labRolesCaptor = ArgumentCaptor.forClass(UserLabUnitRoles.class);
        verify(userRoleService).saveOrUpdateUserLabUnitRoles(labRolesCaptor.capture());
        assertEquals(Integer.valueOf(42), labRolesCaptor.getValue().getId());
        assertNotNull(labRolesCaptor.getValue().getLabUnitRoleMap());
        assertTrue(labRolesCaptor.getValue().getLabUnitRoleMap().isEmpty());
    }

    @Test
    public void copyPermissions_copiesLabUnitRoles_whenSourceUserHasThem() {
        LabUnitRoleMap sourceMap = new LabUnitRoleMap();
        sourceMap.setLabUnit("36");
        sourceMap.setRoles(Set.of("20"));
        UserLabUnitRoles sourceLabRoles = new UserLabUnitRoles();
        sourceLabRoles.setId(77);
        sourceLabRoles.setLabUnitRoleMap(Set.of(sourceMap));

        when(userRoleService.getRoleIdsForUser("77")).thenReturn(List.of("10", "20"));
        when(userRoleService.getUserLabUnitRoles("77")).thenReturn(sourceLabRoles);
        when(userRoleService.getUserLabUnitRoles("42")).thenReturn(null);

        LoginUser loginUser = newLoginUser("jcopied2");
        SystemUser systemUser = newSystemUser("jcopied2");

        userService.updateLoginUserFromCopiedUser(loginUser, true, systemUser, true, "77", "1");

        ArgumentCaptor<UserLabUnitRoles> labRolesCaptor = ArgumentCaptor.forClass(UserLabUnitRoles.class);
        verify(userRoleService).saveOrUpdateUserLabUnitRoles(labRolesCaptor.capture());
        Set<LabUnitRoleMap> savedMaps = labRolesCaptor.getValue().getLabUnitRoleMap();
        assertEquals(1, savedMaps.size());
        LabUnitRoleMap saved = savedMaps.iterator().next();
        assertEquals("36", saved.getLabUnit());
        assertEquals(Set.of("20"), saved.getRoles());
    }

    @Test
    public void copyPermissions_doesNotWriteLoginOrUser_whenReadingSourceLabUnitRolesFails() {
        when(userRoleService.getRoleIdsForUser("77")).thenReturn(List.of("10"));
        when(userRoleService.getUserLabUnitRoles("77")).thenThrow(new LIMSRuntimeException("db failure"));

        LoginUser loginUser = newLoginUser("jfail");
        SystemUser systemUser = newSystemUser("jfail");

        assertThrows(LIMSRuntimeException.class,
                () -> userService.updateLoginUserFromCopiedUser(loginUser, true, systemUser, true, "77", "1"));

        verify(loginService, never()).insert(any());
        verify(systemUserService, never()).insert(any());
    }

    @Test
    public void saveUserLabUnitRoles_handlesNullMapSafely() {
        SystemUser systemUser = newSystemUser("jnull");
        systemUser.setId("42");
        when(userRoleService.getUserLabUnitRoles("42")).thenReturn(null);

        userService.saveUserLabUnitRoles(systemUser, (Map<String, Set<String>>) null, "1");

        ArgumentCaptor<UserLabUnitRoles> labRolesCaptor = ArgumentCaptor.forClass(UserLabUnitRoles.class);
        verify(userRoleService).saveOrUpdateUserLabUnitRoles(labRolesCaptor.capture());
        assertTrue(labRolesCaptor.getValue().getLabUnitRoleMap().isEmpty());
    }

    private LoginUser newLoginUser(String loginName) {
        LoginUser lu = new LoginUser();
        lu.setLoginName(loginName);
        return lu;
    }

    private SystemUser newSystemUser(String loginName) {
        SystemUser su = new SystemUser();
        su.setLoginName(loginName);
        return su;
    }
}
