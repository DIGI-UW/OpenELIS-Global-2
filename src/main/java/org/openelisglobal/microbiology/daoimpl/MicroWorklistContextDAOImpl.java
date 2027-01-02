package org.openelisglobal.microbiology.daoimpl;

import java.sql.Date;
import java.sql.Timestamp;
import java.util.List;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.common.services.TableIdService;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.microbiology.dao.MicroWorklistContextDAO;
import org.openelisglobal.microbiology.form.MicroWhonetPatientContext;
import org.openelisglobal.microbiology.form.MicroWorklistActivityContext;
import org.openelisglobal.microbiology.form.MicroWorklistRecentActivityContext;
import org.openelisglobal.microbiology.form.MicroWorklistSpecimenContext;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class MicroWorklistContextDAOImpl extends BaseDAOImpl<MicroCase, String> implements MicroWorklistContextDAO {

    static final String SPECIMEN_CONTEXT_HQL = "select sampleItem.id, sample.accessionNumber, person.lastName, person.firstName, type.description, sampleItem.collectionDate, type.id, site.name, site.code "
            + "from SampleItem sampleItem join sampleItem.sample sample "
            + "left join SampleHuman sampleHuman on sampleHuman.sampleId = sample.id "
            + "left join Patient patient on patient.id = sampleHuman.patientId "
            + "left join patient.person person left join sampleItem.typeOfSample type "
            + "left join MicroCase microCase on microCase.sampleItemId = sampleItem.id "
            + "left join VectorSamplingSite site on site.id = microCase.siteId "
            + "where sampleItem.id in (:sampleItemIds)";

    static final String WHONET_PATIENT_CONTEXT_HQL = "select sampleItem.id, patient.id, patient.nationalId, "
            + "person.firstName, person.lastName, patient.gender, patient.birthDate, sample.accessionNumber, "
            + "sample.enteredDate, sampleItem.collectionDate, type.id, type.description, type.whonetCode, "
            + "sample.gpsLatitude, sample.gpsLongitude, sampleItem.sortOrder from SampleItem sampleItem join sampleItem.sample sample "
            + "left join SampleHuman sampleHuman on sampleHuman.sampleId = sample.id "
            + "left join Patient patient on patient.id = sampleHuman.patientId "
            + "left join patient.person person left join sampleItem.typeOfSample type "
            + "where sampleItem.id in (:sampleItemIds)";

    private static final String ORDERING_ORGANIZATION_SQL = "(select min(o.name) from clinlims.sample_requester r "
            + "join clinlims.organization o on o.id = r.requester_id "
            + "join clinlims.organization_organization_type t on t.org_id = o.id "
            + "where r.sample_id = s.id and r.requester_type_id = :requester and cast(t.org_type_id as text) = :%s)";

    static final String WHONET_ORDER_LOCATION_SQL = "select cast(s.id as text) as sample_id, "
            + ORDERING_ORGANIZATION_SQL.formatted("site") + " as institution, "
            + ORDERING_ORGANIZATION_SQL.formatted("ward")
            + " as ward from clinlims.sample s where s.id in (:sampleIds)";

    static final String LATEST_ACTIVITY_CONTEXT_HQL = "select activity.caseId, activity.occurredAt, activity.performedBy, user.firstName, user.lastName "
            + "from MicroCaseActivity activity left join SystemUser user on user.id = activity.performedBy "
            + "where activity.caseId in (:caseIds) and not exists ("
            + "select newer.id from MicroCaseActivity newer where newer.caseId = activity.caseId and ("
            + "newer.occurredAt > activity.occurredAt or (newer.occurredAt = activity.occurredAt "
            + "and newer.id > activity.id)))";

    static final String RECENT_ACTIVITY_CONTEXT_HQL = "select activity.caseId, activity.occurredAt, activity.performedBy, user.firstName, user.lastName, "
            + "activity.activityType, activity.note from MicroCaseActivity activity "
            + "left join SystemUser user on user.id = activity.performedBy "
            + "where activity.caseId in (:caseIds) order by activity.occurredAt desc, activity.id desc";

    public MicroWorklistContextDAOImpl() {
        super(MicroCase.class);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroWorklistSpecimenContext> getSpecimenContexts(List<String> sampleItemIds) {
        if (sampleItemIds.isEmpty()) {
            return List.of();
        }
        Query<Object[]> query = entityManager.unwrap(Session.class).createQuery(SPECIMEN_CONTEXT_HQL, Object[].class);
        query.setParameterList("sampleItemIds", sampleItemIds);
        return query.list().stream()
                .map(values -> new MicroWorklistSpecimenContext(text(values[0]), text(values[1]),
                        values[7] == null ? patientDisplay(values[2], values[3])
                                : String.join(" \u00b7 ",
                                        java.util.stream.Stream.of(text(values[7]), text(values[8]))
                                                .filter(value -> !value.isEmpty()).toList()),
                        text(values[4]), timestampValue(values[5]), text(values[6])))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroWhonetPatientContext> getWhonetPatientContexts(List<String> sampleItemIds) {
        if (sampleItemIds.isEmpty()) {
            return List.of();
        }
        Query<Object[]> query = entityManager.unwrap(Session.class).createQuery(WHONET_PATIENT_CONTEXT_HQL,
                Object[].class);
        query.setParameterList("sampleItemIds", sampleItemIds);
        return query.list().stream()
                .map(values -> new MicroWhonetPatientContext(text(values[0]), text(values[1]), text(values[2]),
                        text(values[3]), text(values[4]), text(values[5]), timestampValue(values[6]), text(values[7]),
                        dateValue(values[8]), timestampValue(values[9]), text(values[10]), text(values[11]),
                        text(values[12]), (Double) values[13], (Double) values[14], text(values[15])))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<OrderLocation> getWhonetOrderLocations(List<String> sampleIds) {
        if (sampleIds.isEmpty()) {
            return List.of();
        }
        var tableIds = TableIdService.getInstance();
        var query = entityManager.createNativeQuery(WHONET_ORDER_LOCATION_SQL);
        query.setParameter("requester", tableIds.ORGANIZATION_REQUESTER_TYPE_ID);
        query.setParameter("site", tableIds.REFERRING_ORG_TYPE_ID);
        query.setParameter("ward", tableIds.REFERRING_ORG_DEPARTMENT_TYPE_ID);
        query.setParameter("sampleIds", sampleIds.stream().map(Long::valueOf).toList());
        @SuppressWarnings("unchecked")
        List<Object[]> rows = query.getResultList();
        String laboratory = ConfigurationProperties.getInstance().getPropertyValue(Property.SiteName);
        return rows.stream()
                .map(row -> new OrderLocation(text(row[0]), text(row[1] == null ? laboratory : row[1]), text(row[2])))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroWorklistActivityContext> getLatestActivityContexts(List<String> caseIds) {
        if (caseIds.isEmpty()) {
            return List.of();
        }
        Query<Object[]> query = entityManager.unwrap(Session.class).createQuery(LATEST_ACTIVITY_CONTEXT_HQL,
                Object[].class);
        query.setParameterList("caseIds", caseIds);
        return query.list().stream().map(values -> new MicroWorklistActivityContext(text(values[0]),
                timestampValue(values[1]), text(values[2]), text(values[3]), text(values[4]))).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroWorklistRecentActivityContext> getRecentActivityContexts(List<String> caseIds, int limit) {
        if (caseIds.isEmpty() || limit <= 0) {
            return List.of();
        }
        Query<Object[]> query = entityManager.unwrap(Session.class).createQuery(RECENT_ACTIVITY_CONTEXT_HQL,
                Object[].class);
        query.setParameterList("caseIds", caseIds);
        query.setMaxResults(limit);
        return query.list().stream()
                .map(values -> new MicroWorklistRecentActivityContext(text(values[0]), timestampValue(values[1]),
                        text(values[2]), text(values[3]), text(values[4]), text(values[5]), text(values[6])))
                .toList();
    }

    private String patientDisplay(Object lastName, Object firstName) {
        String last = text(lastName);
        String first = text(firstName);
        if (last.isEmpty()) {
            return first;
        }
        return first.isEmpty() ? last : last + ", " + first;
    }

    private String text(Object value) {
        return value == null ? "" : value.toString().trim();
    }

    static Timestamp timestampValue(Object value) {
        if (value == null || value instanceof Timestamp) {
            return (Timestamp) value;
        }
        if (value instanceof java.util.Date date) {
            return new Timestamp(date.getTime());
        }
        throw new IllegalArgumentException("Unsupported timestamp value type: " + value.getClass().getName());
    }

    static Date dateValue(Object value) {
        if (value == null || value instanceof Date) {
            return (Date) value;
        }
        if (value instanceof java.util.Date date) {
            return new Date(date.getTime());
        }
        throw new IllegalArgumentException("Unsupported date value type: " + value.getClass().getName());
    }
}
