package org.openelisglobal.vector.service;

import java.util.List;
import java.util.Optional;
import org.openelisglobal.common.service.BaseObjectService;
import org.openelisglobal.vector.valueholder.VectorSamplingSite;

public interface VectorSamplingSiteService extends BaseObjectService<VectorSamplingSite, Integer> {

    List<VectorSamplingSite> getByType(String type);

    List<VectorSamplingSite> getActive();

    VectorSamplingSite getByCode(String code);

    List<VectorSamplingSite> search(String searchTerm);

    VectorSamplingSite getByOrganizationId(Integer organizationId);

    List<VectorSamplingSite> getByOrganizationIds(List<Integer> organizationIds);

    VectorSamplingSite patchUpdate(Integer id, VectorSamplingSite patch, String sysUserId);

    /**
     * Saves a site changed outside the Locations menu (order entry's Edit details)
     * and keeps its linked organization in step, as insert and patchUpdate do.
     */
    VectorSamplingSite updateWithOrganization(VectorSamplingSite site);

    /**
     * The other site that already holds {@code code}, if site {@code siteId} were
     * given it.
     */
    Optional<VectorSamplingSite> otherSiteHolding(Integer siteId, String code);
}
