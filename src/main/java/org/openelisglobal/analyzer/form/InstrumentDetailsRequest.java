package org.openelisglobal.analyzer.form;

import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * What describes an instrument in the register (OGC-1015 FR-A2). For an
 * instrument that does not send results every field applies; for a connected
 * analyzer the name, lab units and tests are set up with its connection, so
 * only the kind and the descriptive fields are taken.
 */
public class InstrumentDetailsRequest {

    @Size(max = 100)
    private String name;

    private String kindId;

    @Size(max = 200)
    private String makeModel;

    @Size(max = 100)
    private String serialNumber;

    @Size(max = 100)
    private String assetTag;

    @Size(max = 200)
    private String location;

    private List<String> labUnitIds;

    private List<String> usedForTestIds;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getKindId() {
        return kindId;
    }

    public void setKindId(String kindId) {
        this.kindId = kindId;
    }

    public String getMakeModel() {
        return makeModel;
    }

    public void setMakeModel(String makeModel) {
        this.makeModel = makeModel;
    }

    public String getSerialNumber() {
        return serialNumber;
    }

    public void setSerialNumber(String serialNumber) {
        this.serialNumber = serialNumber;
    }

    public String getAssetTag() {
        return assetTag;
    }

    public void setAssetTag(String assetTag) {
        this.assetTag = assetTag;
    }

    public String getLocation() {
        return location;
    }

    public void setLocation(String location) {
        this.location = location;
    }

    public List<String> getLabUnitIds() {
        return labUnitIds;
    }

    public void setLabUnitIds(List<String> labUnitIds) {
        this.labUnitIds = labUnitIds;
    }

    public List<String> getUsedForTestIds() {
        return usedForTestIds;
    }

    public void setUsedForTestIds(List<String> usedForTestIds) {
        this.usedForTestIds = usedForTestIds;
    }
}
