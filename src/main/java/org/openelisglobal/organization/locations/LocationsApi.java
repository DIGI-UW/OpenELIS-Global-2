package org.openelisglobal.organization.locations;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.openelisglobal.organization.service.OrganizationChangeService.FieldChange;

/**
 * OGC-1363: the shapes the Locations and Organizations menu exchanges with its
 * REST endpoints. Every record in the menu is an Organization; its kind
 * (facility, ward, site, area) is derived from its organization types.
 */
public final class LocationsApi {

    private LocationsApi() {
    }

    public static final String KIND_FACILITY = "facility";
    public static final String KIND_WARD = "ward";
    public static final String KIND_SITE = "site";
    public static final String KIND_AREA = "area";

    public static final String VIEW_ORGANIZATIONS = "organizations";
    public static final String VIEW_SITES = "sites";

    public static final String STATUS_ACTIVE = "active";
    public static final String STATUS_INACTIVE = "inactive";
    public static final String STATUS_ALL = "all";

    public static final String SOURCE_REGISTRY = "REGISTRY";
    public static final String SOURCE_LOCAL = "LOCAL";
    public static final String SOURCE_IMPORT = "IMPORT";

    private static final Pattern FHIR_ID = Pattern
            .compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    /**
     * A FHIR id as OpenELIS writes it: a UUID in its full 8-4-4-4-12 form. Null for
     * anything else, including the short forms UUID.fromString accepts.
     */
    public static UUID parseFhirId(String value) {
        if (value == null || !FHIR_ID.matcher(value.trim()).matches()) {
            return null;
        }
        return UUID.fromString(value.trim());
    }

    public static final List<String> REFERRAL_STATUSES = List.of("Approved", "Under evaluation", "Suspended",
            "Not approved");

    public record TypeRef(String id, String name, Integer hierarchyLevel) {
    }

    public record ListRef(String id, String label) {
    }

    /**
     * The area a record is placed in: the most specific area, its level, and the
     * full path top-down.
     */
    public record LocationRef(String id, String name, String levelName, List<String> path) {
    }

    public record Usage(int open, int total) {
    }

    /** One identifier value that more than one record of a kind carries. */
    public record IdentifierCollision(String label, String value, List<CollisionRecord> records) {
    }

    public record CollisionRecord(String id, String name, String kind) {
    }

    public record Identifier(Integer id, String label, String value, boolean reporting) {
    }

    public record Row(String id, String name, String shortName, String code, String kind, List<TypeRef> types,
            ListRef category, ListRef ownership, LocationRef location, int wardCount, String siteType, Usage inUse,
            boolean active, boolean registry, boolean reviewOverdue, boolean accreditationExpired, String matchNote) {
    }

    public record Page(List<Row> items, long total, int page, int pageSize) {
    }

    public record Referral(String approvalStatus, String accreditationBody, String accreditationNumber,
            String accreditationExpiry, String lastReviewDate, String nextReviewDue, String reviewNotes,
            String fhirId) {
    }

    public record Site(Integer siteId, String siteType, String subtype, String environmentalZone) {
    }

    /**
     * {@code reportEmails} (OGC-1506 FR-B1): the ward's own report addresses, added
     * to its facility's.
     */
    public record Ward(String id, String name, String code, String serviceType, String contactName, String phone,
            String email, BigDecimal gpsLatitude, BigDecimal gpsLongitude, boolean gpsInherited, Usage inUse,
            boolean active, Long lastupdated, List<String> reportEmails) {
    }

    /**
     * OGC-1753: the facility a facility reports through, with its code and the area
     * path it sits in, so the picker tells two health centres of one name apart.
     */
    public record FacilityRef(String id, String name, String code, LocationRef location, boolean active) {
    }

    /**
     * {@code reportEmails} and {@code reportPhone} (OGC-1506 FR-B1): the Result
     * delivery addresses, separate from the general email and phone.
     */
    public record Detail(Row row, String parentId, String streetAddress, String city, String state, String zipCode,
            String phone, String fax, String email, String internetAddress, String contactName, String description,
            BigDecimal gpsLatitude, BigDecimal gpsLongitude, String serviceType, String source,
            List<Identifier> identifiers, List<Ward> wards, Referral referral, Site site, Long lastupdated,
            int historyCount, boolean positionManaged, String fhirId, FacilityRef supervisingFacility,
            List<String> reportEmails, String reportPhone) {
    }

    /**
     * {@code supervisingFacilityId} (OGC-1753): null keeps the stored supervising
     * facility, so a caller that does not know the field never clears it; blank
     * clears it. {@code reportEmails} and {@code reportPhone} (OGC-1506 FR-B1) work
     * the same way: null keeps the stored value, an empty list or blank clears it.
     * They apply to facilities only.
     */
    public record SaveRequest(String id, String kind, String name, String shortName, List<String> typeIds,
            String categoryId, String ownershipId, String description, String parentId, String streetAddress,
            String city, String state, String zipCode, BigDecimal gpsLatitude, BigDecimal gpsLongitude,
            String contactName, String phone, String fax, String email, String internetAddress,
            List<Identifier> identifiers, Referral referral, Site site, String serviceType, Long lastupdated,
            String supervisingFacilityId, List<String> reportEmails, String reportPhone) {
    }

    public record SaveResult(Detail detail, List<String> warnings) {
    }

    /**
     * {@code reportEmails} (OGC-1506 FR-B1): null keeps the ward's stored report
     * addresses; an empty list clears them.
     */
    public record WardRequest(String id, String name, String code, String serviceType, String contactName, String phone,
            String email, BigDecimal gpsLatitude, BigDecimal gpsLongitude, Long lastupdated,
            List<String> reportEmails) {
    }

    public record ActiveRequest(List<String> ids, boolean active, boolean includeChildren) {
    }

    public record ActiveResult(List<String> changed, List<String> names) {
    }

    public record ChildUsage(String id, String name, String kind, Usage inUse) {
    }

    public record UsageDetail(String id, String name, String kind, Usage inUse, List<ChildUsage> activeChildren) {
    }

    public record AreaLevel(Integer level, String name, String typeId) {
    }

    public record Area(String id, String name, String code, Integer level, String levelName, String parentId,
            boolean active, int childCount, boolean matched, Long lastupdated) {
    }

    public record AreaRequest(String id, String name, String code, String parentId, Long lastupdated) {
    }

    public record HistoryEntry(Integer id, String when, String user, String action, List<FieldChange> changes) {
    }

    /**
     * This laboratory's own facility organization: the record other OpenELIS labs
     * address referrals to, by its FHIR id.
     */
    public record ThisLaboratory(String id, String name, String fhirId) {
    }

    public record Lists(List<ListRef> categories, List<ListRef> ownerships, List<ListRef> serviceTypes,
            List<ListRef> siteTypes, List<ListRef> environmentalZones, List<ListRef> referralStatuses,
            List<String> identifierLabels, List<TypeRef> facilityTypes, List<AreaLevel> areaLevels) {
    }

    public record Query(String view, String q, List<String> typeIds, String locationId, List<String> categoryIds,
            List<String> ownershipIds, String status, boolean reviewOverdue, String sort, int page, int pageSize) {
    }
}
