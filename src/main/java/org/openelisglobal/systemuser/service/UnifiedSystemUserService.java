package org.openelisglobal.systemuser.service;

import java.util.List;
import org.openelisglobal.login.valueholder.LoginUser;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.openelisglobal.userrole.valueholder.UserRole;

public interface UnifiedSystemUserService {

    /**
     * Whether the signed-in user is a Global Administrator, whichever way they got
     * there: an assigned role, the built-in admin login, or a role granted by the
     * single sign-on provider.
     */
    boolean callerIsGlobalAdministrator();

    /**
     * Whether the signed-in user may change the account with this profile and
     * login. Only a Global Administrator may change another one or the built-in
     * admin login, and a profile and a login of different accounts are refused for
     * everyone.
     */
    boolean canManageAccount(String systemUserId, Integer loginUserId);

    /** Whether a login exists under the name stored on this profile. */
    boolean hasLogin(String systemUserId);

    void deleteData(List<UserRole> userRoles, List<SystemUser> systemUsers, List<LoginUser> loginUsers,
            String sysUserId);
}
