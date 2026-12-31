package org.openelisglobal.sampleitem.service;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.openelisglobal.common.service.BaseObjectService;
import org.openelisglobal.qc.valueholder.SampleItemQcProfile;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;

public interface SampleItemService extends BaseObjectService<SampleItem, String> {
    void getData(SampleItem sampleItem);

    SampleItem getData(String sampleItemId);

    /**
     * A copy of the item as stored, to pass to {@code updateAgainst} after changing
     * the loaded item in place. Take it before the first change: in the same
     * session the audit's own re-read returns the changed instance.
     */
    SampleItem getStoredCopy(String sampleItemId);

    /**
     * The highest sort order among all of the sample's items, removed ones
     * included, so a new item never takes a removed item's number. 0 when the
     * sample has none.
     */
    int getHighestSortOrder(String sampleId);

    List<SampleItem> getSampleItemsBySampleIdAndType(String sampleId, TypeOfSample typeOfSample);

    List<SampleItem> getPageOfSampleItems(int startingRecNo);

    List<SampleItem> getAllSampleItems();

    List<SampleItem> getSampleItemsBySampleId(String id);

    /**
     * The live aliquots taken from an item: its children on the same order that
     * carry an aliquot number ({@code SpecimenAddress.isAliquot}), not voided or
     * rejected. Read from the order's items rather than the item's own collection,
     * which can miss an aliquot made in the same session. A rejection of the item
     * takes these with it (OGC-1200).
     */
    List<SampleItem> getLiveAliquotsOf(SampleItem item);

    List<SampleItem> getSampleItemsBySampleIdAndStatus(String id, Set<String> includedStatusList);

    void getDataBySample(SampleItem sampleItem);

    String getTypeOfSampleId(SampleItem sampleItem);

    List<SampleItem> getSampleItemsByExternalID(String externalId);

    boolean insertAliquots(SampleItem lastSampleItem, List<SampleItem> sampleItemsToInsert,
            List<List<String>> analysisGroups);

    Optional<SampleItemQcProfile> getQcProfile(String sampleItemId);

    /** The QC profiles of those of the sample items that have one. */
    List<SampleItemQcProfile> getQcProfiles(List<String> sampleItemIds);

    /** The QC profiles of the field duplicates made of the sample items. */
    List<SampleItemQcProfile> getDuplicatesOf(List<String> parentSampleItemIds);
}
