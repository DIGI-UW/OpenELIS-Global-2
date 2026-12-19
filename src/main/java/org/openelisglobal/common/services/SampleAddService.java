/**
 * The contents of this file are subject to the Mozilla Public License Version 1.1 (the "License");
 * you may not use this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.mozilla.org/MPL/
 *
 * <p>Software distributed under the License is distributed on an "AS IS" basis, WITHOUT WARRANTY OF
 * ANY KIND, either express or implied. See the License for the specific language governing rights
 * and limitations under the License.
 *
 * <p>The Original Code is OpenELIS code.
 *
 * <p>Copyright (C) ITECH, University of Washington, Seattle WA. All Rights Reserved.
 */
package org.openelisglobal.common.services;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringTokenizer;
import java.util.UUID;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.validator.GenericValidator;
import org.dom4j.Document;
import org.dom4j.DocumentException;
import org.dom4j.DocumentHelper;
import org.dom4j.Element;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.formfields.FormFields;
import org.openelisglobal.common.formfields.FormFields.Field;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.StatusService.SampleStatus;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.observationhistory.valueholder.ObservationHistory;
import org.openelisglobal.observationhistorytype.service.ObservationHistoryTypeService;
import org.openelisglobal.observationhistorytype.valueholder.ObservationHistoryType;
import org.openelisglobal.orderentry.service.SampleReceiptAndArrival;
import org.openelisglobal.panel.service.PanelService;
import org.openelisglobal.panel.valueholder.Panel;
import org.openelisglobal.panelitem.service.PanelItemService;
import org.openelisglobal.panelitem.valueholder.PanelItem;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.openelisglobal.unitofmeasure.service.UnitOfMeasureService;
import org.springframework.context.annotation.DependsOn;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Service;

@Service
@Scope("prototype")
@DependsOn({ "springContext" })
public class SampleAddService {
    private final String xml;
    private final String currentUserId;
    private final Sample sample;
    private final List<SampleTestCollection> sampleItemsTests = new ArrayList<>();
    private final String receivedDate;
    private final Map<String, Panel> panelIdPanelMap = new HashMap<>();
    private final Set<UUID> claimedClientKeys = new HashSet<>();
    private boolean xmlProcessed = false;
    private int sampleItemIdIndex = 0;
    private static final boolean USE_RECEIVE_DATE_FOR_COLLECTION_DATE = !FormFields.getInstance()
            .useField(Field.CollectionDate);

    private static TypeOfSampleService typeOfSampleService = SpringContext.getBean(TypeOfSampleService.class);
    private static PanelService panelService = SpringContext.getBean(PanelService.class);
    private static PanelItemService panelItemService = SpringContext.getBean(PanelItemService.class);
    private static ObservationHistoryTypeService ohtService = SpringContext
            .getBean(ObservationHistoryTypeService.class);
    private static UnitOfMeasureService unitOfMeasureService = SpringContext.getBean(UnitOfMeasureService.class);

    private static String getObservationHistoryTypeId(String name) {
        ObservationHistoryType oht;
        oht = ohtService.getByName(name);
        if (oht != null) {
            return oht.getId();
        }

        return null;
    }

    public SampleAddService(String xml, String currentUserId, Sample sample, String receiveDate) {
        this.xml = xml;
        this.currentUserId = currentUserId;
        this.sample = sample;
        receivedDate = receiveDate;
    }

    public List<SampleTestCollection> createSampleTestCollection() {
        xmlProcessed = true;
        String collectionDateFromRecieveDate = null;
        if (USE_RECEIVE_DATE_FOR_COLLECTION_DATE) {
            collectionDateFromRecieveDate = receivedDate + " 00:00:00";
        }

        try {
            Document sampleDom = DocumentHelper.parseText(xml);

            String orderRequiredBy = sampleDom.getRootElement().attributeValue("requiredBy");
            if (!GenericValidator.isBlankOrNull(orderRequiredBy)) {
                try {
                    sample.setRequiredBy(
                            DateUtil.convertStringDateToTimestampWithPatternNoLocale(orderRequiredBy, "yyyy-MM-dd"));
                } catch (Exception e) {
                    LogEvent.logError("SampleAddService", "createSampleTestCollection",
                            "Failed to parse requiredBy=" + orderRequiredBy + ": " + e.getMessage());
                }
            }

            for (@SuppressWarnings("rawtypes")
            Iterator i = sampleDom.getRootElement().elementIterator("sample"); i.hasNext();) {
                sampleItemIdIndex++;

                Element sampleItem = (Element) i.next();

                String testIDs = sampleItem.attributeValue("tests");
                String panelIDs = sampleItem.attributeValue("panels");
                Map<String, String> testIdToUserSectionMap = getTestIdToSelectionMap(
                        sampleItem.attributeValue("testSectionMap"));
                Map<String, String> testIdToSampleTypeMap = getTestIdToSelectionMap(
                        sampleItem.attributeValue("testSampleTypeMap"));

                String collectionDate = sampleItem.attributeValue("date") == null ? null
                        : sampleItem.attributeValue("date").trim();
                String collectionTime = sampleItem.attributeValue("time") == null ? null
                        : sampleItem.attributeValue("time").trim();
                String collectionDateTime = null;
                String rejectedValue = sampleItem.attributeValue("rejected") == null ? null
                        : sampleItem.attributeValue("rejected").trim();
                boolean rejected = StringUtils.isNotBlank(rejectedValue) ? Boolean.parseBoolean(rejectedValue) : false;
                String rejectReasonId = sampleItem.attributeValue("rejectReasonId") == null ? null
                        : sampleItem.attributeValue("rejectReasonId").trim();

                if (!GenericValidator.isBlankOrNull(collectionDate)
                        && !GenericValidator.isBlankOrNull(collectionTime)) {
                    collectionDateTime = collectionDate + " " + collectionTime;
                } else if (!GenericValidator.isBlankOrNull(collectionDate)
                        && GenericValidator.isBlankOrNull(collectionTime)) {
                    collectionDateTime = collectionDate + " 00:00";
                }

                augmentPanelIdToPanelMap(panelIDs);
                List<ObservationHistory> initialConditionList = null;
                if (FormFields.getInstance().useField(Field.InitialSampleCondition)) {
                    initialConditionList = addInitialSampleConditions(sampleItem, initialConditionList);
                }
                ObservationHistory sampleNature = null;
                if (FormFields.getInstance().useField(Field.SampleNature)) {
                    sampleNature = getSampleNature(sampleItem);
                }

                SampleItem item = new SampleItem();
                item.setSysUserId(currentUserId);
                item.setSample(sample);
                String typeOfSampleId = sampleItem.attributeValue("typeId");
                if (GenericValidator.isBlankOrNull(typeOfSampleId)) {
                    typeOfSampleId = sampleItem.attributeValue("sampleID");
                }
                item.setTypeOfSample(typeOfSampleService.getTypeOfSampleById(typeOfSampleId));
                item.setSortOrder(Integer.toString(sampleItemIdIndex));
                if (rejected) {
                    item.setStatusId(
                            SpringContext.getBean(IStatusService.class).getStatusID(SampleStatus.SampleRejected));
                } else {
                    item.setStatusId(SpringContext.getBean(IStatusService.class).getStatusID(SampleStatus.Entered));
                }
                item.setCollector(sampleItem.attributeValue("collector"));
                item.setCollectionConditions(sampleItem.attributeValue("collectionConditions"));
                item.setCollectionMethod(sampleItem.attributeValue("collectionMethod"));
                item.setSampleTemperature(sampleItem.attributeValue("sampleTemperature"));
                item.setSpecimenOrigin(sampleItem.attributeValue("specimenOrigin"));
                String setNumber = sampleItem.attributeValue("cultureSetNumber");
                item.setCultureSetNumber(GenericValidator.isBlankOrNull(setNumber) ? null : Integer.valueOf(setNumber));
                item.setBodySite(sampleItem.attributeValue("bodySite"));
                item.setContainer(sampleItem.attributeValue("container"));
                String containerTypeId = StringUtils.trimToNull(sampleItem.attributeValue("containerTypeId"));
                if (containerTypeId != null && !StringUtils.isNumeric(containerTypeId)) {
                    throw new IllegalArgumentException("order.sample.container.refused");
                }
                item.setContainerTypeId(containerTypeId == null ? null : Long.valueOf(containerTypeId));
                item.setLocationDetails(sampleItem.attributeValue("locationDetails"));
                item.setGpsLatitude(sampleItem.attributeValue("gpsLatitude"));
                item.setGpsLongitude(sampleItem.attributeValue("gpsLongitude"));
                item.setLabPerformedSampling(Boolean.parseBoolean(sampleItem.attributeValue("labPerformedSampling")));
                // Vector collection site stamped at intake (order-level site → per-item
                // location) so the surveillance dashboard groups by site immediately.
                item.setCollectionLocationId(sampleItem.attributeValue("collectionLocationId"));

                String receivedDateStr = sampleItem.attributeValue("receivedDate");
                String receivedTimeStr = sampleItem.attributeValue("receivedTime");
                if (!GenericValidator.isBlankOrNull(receivedDateStr)) {
                    String receivedDateTime = receivedDateStr;
                    if (!GenericValidator.isBlankOrNull(receivedTimeStr)) {
                        receivedDateTime += " " + receivedTimeStr;
                    } else {
                        receivedDateTime += " 00:00";
                    }
                    try {
                        Timestamp ts = DateUtil.convertStringDateToTimestamp(receivedDateTime);
                        item.setReceivedDate(ts);
                    } catch (Exception e) {
                        LogEvent.logError("SampleAddService", "createSampleTestCollection",
                                "Failed to parse receivedDateTime=" + receivedDateTime + ": " + e.getMessage());
                    }
                }
                SampleReceiptAndArrival.apply(item, sampleItem.attributeValue("receivedById"),
                        sampleItem.attributeValue("arrivalCondition"), sampleItem.attributeValue("arrivalTemperature"),
                        currentUserId, new Timestamp(System.currentTimeMillis()));

                String quantityStr = sampleItem.attributeValue("quantity");
                if (quantityStr != null && !quantityStr.trim().isEmpty()) {
                    item.setQuantity(Double.valueOf(quantityStr));
                }

                item.setExternalId(sample.getAccessionNumber() + "-" + sampleItemIdIndex);
                item.setFhirUuid(claimClientKey(sampleItem.attributeValue("clientKey")));

                String uomId = sampleItem.attributeValue("uom");
                if (uomId != null && !uomId.trim().isEmpty()) {
                    item.setUnitOfMeasure(unitOfMeasureService.getUnitOfMeasureById(uomId));
                }

                item.setRejected(rejected);
                item.setRejectReasonId(rejectReasonId);

                if (!GenericValidator.isBlankOrNull(collectionDateTime)) {
                    item.setCollectionDate(DateUtil.convertStringDateToTimestamp(collectionDateTime));
                }
                List<Test> tests = new ArrayList<>();

                addTests(testIDs, tests);

                // Parse storage location attributes for later assignment
                String storageLocationId = sampleItem.attributeValue("storageLocationId");
                String storageLocationType = sampleItem.attributeValue("storageLocationType");
                String storagePositionCoordinate = sampleItem.attributeValue("storagePositionCoordinate");
                String storageNotes = sampleItem.attributeValue("storageNotes");

                String gpsLatitude = sampleItem.attributeValue("gpsLatitude");
                String gpsLongitude = sampleItem.attributeValue("gpsLongitude");
                String gpsAccuracy = sampleItem.attributeValue("gpsAccuracy");
                String gpsCaptureMethod = sampleItem.attributeValue("gpsCaptureMethod");
                int numOrderLabels = parseLabelQuantity(sampleItem.attributeValue("numOrderLabels"));
                int numSpecimenLabels = parseLabelQuantity(sampleItem.attributeValue("numSpecimenLabels"));

                // Parse existing sample item ID for updates
                String existingSampleItemId = sampleItem.attributeValue("sampleItemId");

                SampleTestCollection stc = new SampleTestCollection(item, tests,
                        USE_RECEIVE_DATE_FOR_COLLECTION_DATE ? collectionDateFromRecieveDate : collectionDateTime,
                        initialConditionList, testIdToUserSectionMap, testIdToSampleTypeMap, sampleNature,
                        storageLocationId, storageLocationType, storagePositionCoordinate, gpsLatitude, gpsLongitude,
                        gpsAccuracy, gpsCaptureMethod, numOrderLabels, numSpecimenLabels);
                stc.existingSampleItemId = existingSampleItemId;
                String requestId = sampleItem.attributeValue("sampleTypeRequestId");
                stc.sampleTypeRequestId = GenericValidator.isBlankOrNull(requestId) ? null : Integer.valueOf(requestId);
                if (stc.sampleTypeRequestId != null && stc.sampleTypeRequestId < 1) {
                    throw new IllegalArgumentException("Requested specimen identity must be positive");
                }
                for (String field : List.of("cultureSetNumber", "container", "containerTypeId", "bodySite", "date",
                        "time", "collectionLocationId")) {
                    if (sampleItem.attributeValue(field) != null)
                        stc.suppliedCollectionFields.add(field);
                }
                stc.storageNotes = storageNotes;
                stc.panelIds = splitIds(panelIDs);

                stc.qcType = sampleItem.attributeValue("qcType");
                stc.qcParentSampleIndex = sampleItem.attributeValue("qcParentSampleIndex");
                stc.qcExpectedValue = sampleItem.attributeValue("qcExpectedValue");

                sampleItemsTests.add(stc);
            }
        } catch (DocumentException e) {
            LogEvent.logDebug(e);
        }

        return sampleItemsTests;
    }

    /**
     * The panel a test was ordered through on this sample: one of the panels
     * selected on the same sample that has the test as a member. A test ordered on
     * its own, or whose panel was selected only on another sample, has no panel.
     */
    public Panel getPanelForTest(SampleTestCollection sampleTestCollection, Test test)
            throws IllegalThreadStateException {
        if (!xmlProcessed) {
            throw new IllegalThreadStateException("createSampleTestCollection must be called first");
        }
        if (sampleTestCollection == null || sampleTestCollection.panelIds.isEmpty()) {
            return null;
        }
        for (PanelItem panelItem : panelItemService.getPanelItemByTestId(test.getId())) {
            if (panelItem.getPanel() == null) {
                continue;
            }
            String panelId = panelItem.getPanel().getId();
            if (sampleTestCollection.panelIds.contains(panelId)) {
                Panel panel = panelIdPanelMap.get(panelId);
                return panel != null ? panel : panelItem.getPanel();
            }
        }
        return null;
    }

    private UUID claimClientKey(String clientKey) {
        if (GenericValidator.isBlankOrNull(clientKey)) {
            return null;
        }
        try {
            UUID key = UUID.fromString(clientKey.trim());
            return claimedClientKeys.add(key) ? key : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private List<String> splitIds(String ids) {
        List<String> result = new ArrayList<>();
        if (ids == null) {
            return result;
        }
        for (String id : ids.split(",")) {
            if (!GenericValidator.isBlankOrNull(id) && !result.contains(id.trim())) {
                result.add(id.trim());
            }
        }
        return result;
    }

    public void setInitialSampleItemOrderValue(int initialValue) {
        sampleItemIdIndex = initialValue;
    }

    private Map<String, String> getTestIdToSelectionMap(String mapPairs) {
        Map<String, String> sectionMap = new HashMap<>();

        String[] maps = mapPairs.split(",");
        for (String map : maps) {
            String[] mapping = map.split(":");
            if (mapping.length == 2) {
                sectionMap.put(mapping[0].trim(), mapping[1].trim());
            }
        }

        return sectionMap;
    }

    private void augmentPanelIdToPanelMap(String panelIDs) {
        for (String id : splitIds(panelIDs)) {
            panelIdPanelMap.put(id, panelService.getPanelById(id));
        }
    }

    private List<ObservationHistory> addInitialSampleConditions(Element sampleItem,
            List<ObservationHistory> initialConditionList) {
        String initialSampleConditionIdString = sampleItem.attributeValue("initialConditionIds");
        if (!GenericValidator.isBlankOrNull(initialSampleConditionIdString)) {
            String[] initialSampleConditionIds = initialSampleConditionIdString.split(",");
            initialConditionList = new ArrayList<>();

            for (int j = 0; j < initialSampleConditionIds.length; ++j) {
                ObservationHistory initialSampleConditions = new ObservationHistory();
                initialSampleConditions.setValue(initialSampleConditionIds[j]);
                initialSampleConditions.setValueType(ObservationHistory.ValueType.DICTIONARY);
                initialSampleConditions
                        .setObservationHistoryTypeId(getObservationHistoryTypeId("initialSampleCondition"));
                initialConditionList.add(initialSampleConditions);
            }
        }
        return initialConditionList;
    }

    private ObservationHistory getSampleNature(Element sampleItem) {
        String sampleNatureId = sampleItem.attributeValue("sampleNatureId");
        ObservationHistory sampleNature = new ObservationHistory();
        if (!GenericValidator.isBlankOrNull(sampleNatureId)) {

            sampleNature.setValue(sampleNatureId);
            sampleNature.setValueType(ObservationHistory.ValueType.DICTIONARY);
            sampleNature.setObservationHistoryTypeId(getObservationHistoryTypeId("sampleNature"));
        }
        return sampleNature;
    }

    /**
     * The tests a sample element lists, each once: a test listed twice for one
     * sample is the same test on the same specimen, not a second request for it, so
     * it is ordered and billed once on every save path that reads the sample XML
     * (OGC-1745).
     */
    private void addTests(String testIDs, List<Test> tests) {
        StringTokenizer tokenizer = new StringTokenizer(testIDs, ",");

        while (tokenizer.hasMoreTokens()) {
            String testId = tokenizer.nextToken().trim();
            if (testId.isEmpty() || tests.stream().anyMatch(listed -> testId.equals(listed.getId()))) {
                continue;
            }
            Test test = new Test();
            test.setId(testId);
            tests.add(test);
        }
    }

    private int parseLabelQuantity(String quantityValue) {
        if (GenericValidator.isBlankOrNull(quantityValue)) {
            return 1;
        }
        try {
            int parsed = Integer.parseInt(quantityValue.trim());
            return parsed > 0 ? parsed : 1;
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    public final class SampleTestCollection {
        public SampleItem item;

        public List<Test> tests;
        public String collectionDate;
        public List<ObservationHistory> initialSampleConditionIdList;
        public Map<String, String> testIdToUserSectionMap;
        public Map<String, String> testIdToUserSampleTypeMap;
        public ObservationHistory sampleNature;

        // gets added as they are persisted
        public List<Analysis> analysises;

        // Storage location info - parsed from sample XML for later assignment
        public String storageLocationId;
        public String storageLocationType;
        public String storagePositionCoordinate;
        public String storageNotes;

        public String gpsLatitude;
        public String gpsLongitude;
        public String gpsAccuracy;
        public String gpsCaptureMethod;
        public int numOrderLabels = 1;
        public int numSpecimenLabels = 1;

        // Existing sample item ID - for updates, identifies which sample_item to update
        public String existingSampleItemId;
        public Integer sampleTypeRequestId;
        public java.util.Set<String> suppliedCollectionFields = new java.util.HashSet<>();

        // Panels selected on this sample; a test is attributed only to one of these
        public List<String> panelIds = new ArrayList<>();

        // QC metadata (OGC-554) - parsed from sample XML for SampleItemQcProfile
        // creation
        public String qcType;
        public String qcParentSampleIndex;
        public String qcExpectedValue;

        public SampleTestCollection(SampleItem item, List<Test> tests, String collectionDate,
                List<ObservationHistory> initialConditionList, Map<String, String> testIdToUserSectionMap,
                Map<String, String> testIdToUserSampleTypeMap, ObservationHistory sampleNature) {
            this.item = item;
            this.tests = tests;
            this.collectionDate = collectionDate;
            this.testIdToUserSectionMap = testIdToUserSectionMap;
            this.testIdToUserSampleTypeMap = testIdToUserSampleTypeMap;
            initialSampleConditionIdList = initialConditionList;
            this.sampleNature = sampleNature;
        }

        public SampleTestCollection(SampleItem item, List<Test> tests, String collectionDate,
                List<ObservationHistory> initialConditionList, Map<String, String> testIdToUserSectionMap,
                Map<String, String> testIdToUserSampleTypeMap, ObservationHistory sampleNature,
                String storageLocationId, String storageLocationType, String storagePositionCoordinate) {
            this(item, tests, collectionDate, initialConditionList, testIdToUserSectionMap, testIdToUserSampleTypeMap,
                    sampleNature);
            this.storageLocationId = storageLocationId;
            this.storageLocationType = storageLocationType;
            this.storagePositionCoordinate = storagePositionCoordinate;
        }

        public SampleTestCollection(SampleItem item, List<Test> tests, String collectionDate,
                List<ObservationHistory> initialConditionList, Map<String, String> testIdToUserSectionMap,
                Map<String, String> testIdToUserSampleTypeMap, ObservationHistory sampleNature,
                String storageLocationId, String storageLocationType, String storagePositionCoordinate,
                String gpsLatitude, String gpsLongitude, String gpsAccuracy, String gpsCaptureMethod) {
            this(item, tests, collectionDate, initialConditionList, testIdToUserSectionMap, testIdToUserSampleTypeMap,
                    sampleNature, storageLocationId, storageLocationType, storagePositionCoordinate);
            this.gpsLatitude = gpsLatitude;
            this.gpsLongitude = gpsLongitude;
            this.gpsAccuracy = gpsAccuracy;
            this.gpsCaptureMethod = gpsCaptureMethod;
        }

        public SampleTestCollection(SampleItem item, List<Test> tests, String collectionDate,
                List<ObservationHistory> initialConditionList, Map<String, String> testIdToUserSectionMap,
                Map<String, String> testIdToUserSampleTypeMap, ObservationHistory sampleNature,
                String storageLocationId, String storageLocationType, String storagePositionCoordinate,
                String gpsLatitude, String gpsLongitude, String gpsAccuracy, String gpsCaptureMethod,
                int numOrderLabels, int numSpecimenLabels) {
            this(item, tests, collectionDate, initialConditionList, testIdToUserSectionMap, testIdToUserSampleTypeMap,
                    sampleNature, storageLocationId, storageLocationType, storagePositionCoordinate, gpsLatitude,
                    gpsLongitude, gpsAccuracy, gpsCaptureMethod);
            this.numOrderLabels = numOrderLabels;
            this.numSpecimenLabels = numSpecimenLabels;
        }
    }
}
