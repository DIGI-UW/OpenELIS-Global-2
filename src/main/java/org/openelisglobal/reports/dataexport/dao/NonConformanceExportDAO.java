package org.openelisglobal.reports.dataexport.dao;

import java.sql.Date;
import java.sql.Timestamp;
import java.util.stream.Stream;
import org.openelisglobal.common.dao.BaseDAO;
import org.openelisglobal.qaevent.valueholder.NcEvent;
import org.openelisglobal.reports.dataexport.form.ExportSnapshot;

public interface NonConformanceExportDAO extends BaseDAO<NcEvent, Integer> {
    record EventRow(Integer eventId, Integer linkId, String specimenId, String accession, String reason, String stage,
            String reporter, Date eventDate, Date recordedDate, String status) {
    }

    record RejectionRow(String id, String specimenId, String accession, String reason, Timestamp recordedDate) {
    }

    Stream<EventRow> events(ExportSnapshot request);

    /**
     * Recorded rejection occurrences in the period. With
     * {@code rejectedSpecimensOnly}, only those on a specimen that is rejected: the
     * Sample rejections report lists rejections, not every non-conformity
     * (OGC-1656).
     */
    Stream<RejectionRow> rejections(ExportSnapshot request, boolean rejectedSpecimensOnly);

    /**
     * A specimen rejected at order entry or since (OGC-1656).
     */
    record SpecimenRejectionRow(String specimenId, String accession, String rejectReasonId, Timestamp rejectedAt) {
    }

    /**
     * Rejections dated by a reason note when no occurrence covers the specimen in
     * the requested period. The specimen's last change supplies a fallback date
     * only when neither a dated note nor an occurrence exists.
     */
    Stream<SpecimenRejectionRow> specimenRejections(ExportSnapshot request);

    /** The reason order entry wrote when it rejected the specimen, if any. */
    String rejectionNote(String specimenId);

    /** A dictionary entry's text, if the id names one. */
    String dictionaryEntry(String id);

    org.openelisglobal.sampleitem.valueholder.SampleItem specimen(String specimenId);

    /**
     * The tests ordered on the specimen in the given lab sections, in order: the
     * Test column stays inside the requester's scope.
     */
    java.util.List<org.openelisglobal.test.valueholder.Test> tests(String specimenId,
            java.util.List<String> labSectionIds);
}
