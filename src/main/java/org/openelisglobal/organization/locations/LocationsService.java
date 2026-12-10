package org.openelisglobal.organization.locations;

import java.util.List;
import java.util.Map;
import org.openelisglobal.organization.locations.LocationsApi.ActiveRequest;
import org.openelisglobal.organization.locations.LocationsApi.ActiveResult;
import org.openelisglobal.organization.locations.LocationsApi.Area;
import org.openelisglobal.organization.locations.LocationsApi.AreaLevel;
import org.openelisglobal.organization.locations.LocationsApi.AreaRequest;
import org.openelisglobal.organization.locations.LocationsApi.Detail;
import org.openelisglobal.organization.locations.LocationsApi.HistoryEntry;
import org.openelisglobal.organization.locations.LocationsApi.IdentifierCollision;
import org.openelisglobal.organization.locations.LocationsApi.Lists;
import org.openelisglobal.organization.locations.LocationsApi.Page;
import org.openelisglobal.organization.locations.LocationsApi.Query;
import org.openelisglobal.organization.locations.LocationsApi.SaveRequest;
import org.openelisglobal.organization.locations.LocationsApi.SaveResult;
import org.openelisglobal.organization.locations.LocationsApi.ThisLaboratory;
import org.openelisglobal.organization.locations.LocationsApi.Usage;
import org.openelisglobal.organization.locations.LocationsApi.UsageDetail;
import org.openelisglobal.organization.locations.LocationsApi.Ward;
import org.openelisglobal.organization.locations.LocationsApi.WardRequest;
import org.openelisglobal.organization.valueholder.Organization;

/**
 * OGC-1363: the Locations and Organizations menu. Every record is an
 * Organization; the service derives its kind from its types, keeps the
 * reporting code, the sampling-site record and the display lists in step with
 * each change, and writes an entry to the record's change history.
 */
public interface LocationsService {

    Page list(Query query);

    Detail get(String id);

    /** This laboratory's own facility organization, or null before it exists. */
    ThisLaboratory thisLaboratory();

    SaveResult save(SaveRequest request, String sysUserId);

    /**
     * As {@link #save(SaveRequest, String)}, recording {@code actor} (an import
     * run) in the history.
     */
    SaveResult save(SaveRequest request, String sysUserId, String actor);

    /**
     * Runs the checks of {@link #save(SaveRequest, String)} and saves nothing.
     * Returns the field errors the save would refuse the request with, empty when
     * it would save, so an import preview rejects a row the apply would reject,
     * with the same reason.
     */
    Map<String, String> check(SaveRequest request);

    /**
     * As {@link #check(SaveRequest)}, for
     * {@link #saveWard(String, WardRequest, String)}. A null {@code organizationId}
     * (a facility the same import adds) skips the checks on the parent.
     */
    Map<String, String> checkWard(String organizationId, WardRequest request);

    /**
     * OGC-1753: links a facility to the facility it reports through, or unlinks it
     * when {@code supervisingFacilityId} is blank. Refuses what a save refuses
     * (another kind than a facility, the facility itself, a cycle) with a
     * {@link LocationsValidationException} on {@code supervisingFacility}, and
     * records the change under {@code actor}.
     */
    void setSupervisingFacility(String id, String supervisingFacilityId, String sysUserId, String actor);

    UsageDetail usage(String id);

    ActiveResult setActive(ActiveRequest request, String sysUserId);

    ActiveResult setActive(ActiveRequest request, String sysUserId, String actor);

    List<Ward> wards(String organizationId, boolean includeInactive);

    Ward saveWard(String organizationId, WardRequest request, String sysUserId);

    Ward saveWard(String organizationId, WardRequest request, String sysUserId, String actor);

    Ward moveWard(String wardId, String newParentId, String sysUserId);

    List<HistoryEntry> history(String id);

    Lists lists();

    List<AreaLevel> areaLevels();

    List<Area> areaChildren(String parentId, String status);

    List<Area> searchAreas(String text, String status);

    Area saveArea(AreaRequest request, String sysUserId);

    Area setAreaActive(String id, boolean active, String sysUserId);

    /**
     * The open and total orders of each record, by id: orders it requested or
     * received and, for a sampling site, orders collected there.
     */
    Map<String, Usage> usageFor(List<Organization> organizations);

    /**
     * Identifier values two or more records of one kind share, such as the codes
     * the upgrade copied from organizations that already shared one, for an admin
     * to resolve.
     */
    List<IdentifierCollision> identifierCollisions();
}
