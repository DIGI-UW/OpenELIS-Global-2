package org.openelisglobal.microbiology.service;

import java.util.Collection;
import java.util.Map;
import java.util.Set;

public interface MicrobiologyCaseAccessService {
    boolean canAccessCase(String caseId, String systemUserId, boolean administrator);

    boolean canAccessSampleItem(String sampleItemId, String systemUserId, boolean administrator);

    Set<String> permittedLabUnitIds(String systemUserId, String roleName);

    /**
     * {@link #permittedLabUnitIds} for several roles of one user, given by role id,
     * with one administrator check and one read of the user's lab unit assignments.
     * Every id asked for is a key; its value is null when the user holds the role
     * in every lab unit.
     */
    Map<String, Set<String>> permittedLabUnitIdsByRoleId(String systemUserId, Collection<String> roleIds);

    boolean hasLabUnitRole(String systemUserId, String labUnitId, String roleName);

    boolean canReadLabUnit(String systemUserId, String labUnitId);

}
