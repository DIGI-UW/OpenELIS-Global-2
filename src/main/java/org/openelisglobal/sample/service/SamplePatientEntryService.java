package org.openelisglobal.sample.service;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.hl7.fhir.r4.model.Task;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrder;
import org.openelisglobal.labelpreset.dto.OrderLabelPersistRequest;
import org.openelisglobal.labelpreset.valueholder.OrderLabelRequest;
import org.openelisglobal.patient.action.bean.PatientManagementInfo;
import org.openelisglobal.sample.action.util.SamplePatientUpdateData;
import org.openelisglobal.sample.bean.SampleOrderItem;
import org.openelisglobal.sample.form.SamplePatientEntryForm;

public interface SamplePatientEntryService {

    void persistData(SamplePatientUpdateData updateData, PatientManagementUpdate patientUpdate,
            PatientManagementInfo patientInfo, SamplePatientEntryForm form, HttpServletRequest request);

    /**
     * Stores the program an order is under and its answers: the order's program
     * sample, and the answers under that program sample's QuestionnaireResponse id,
     * given on its first save. Does nothing when {@code updateData} carries no
     * program sample. Order entry and Modify Order (OGC-1239) both store program
     * answers through this.
     */
    void persistProgramSample(SamplePatientUpdateData updateData);

    /**
     * OGC-285 M5b — persist the Order Entry label requests for a just-saved order
     * (FRS §7.3). Builds the correlation maps the persistence service needs by
     * <em>list position</em> over {@code updateData.getSampleItemsTests()} — the
     * canonical, ordered, ID-bearing source after {@code persistData}: the
     * {@code i}-th {@code SampleTestCollection} is keyed {@code sample_id_local =
     * String.valueOf(i)}, matching the positional {@code sample_id_local} the
     * frontend assigns over the same filtered sample list. Then delegates to
     * {@link org.openelisglobal.labelpreset.service.OrderLabelRequestService#persistRequest}.
     *
     * <p>
     * NOTE: positional keying is deliberate — {@code SampleItem.sortOrder} is a
     * {@code String} ordered lexically ("10" before "2"), so a re-fetch +
     * sort-order path would mis-correlate at &ge;10 samples. {@code updateData} is
     * the in-memory order the controller already holds.
     *
     * @return the persisted rows (empty when {@code payload} is null/empty)
     */
    List<OrderLabelRequest> persistLabelRequests(SamplePatientUpdateData updateData, OrderLabelPersistRequest payload,
            String sysUserId);

    /**
     * The tests on a saved order whose reference range will not be applied because
     * the order's patient has no recorded sex or birth date: its analyses, and the
     * tests and panels still only requested on a sample type.
     */
    List<String> getTestNamesWithRangeNotApplied(org.openelisglobal.sample.valueholder.Sample sample);

    /**
     * Resolves an imported QuestionnaireResponse from an electronic order and
     * prefills the order item's additionalQuestions and matching programId when not
     * already present with a meaningful ID.
     */
    void resolveAndPrefillQuestionnaireResponse(SampleOrderItem sampleOrder, Task task, ElectronicOrder eOrder);
}
