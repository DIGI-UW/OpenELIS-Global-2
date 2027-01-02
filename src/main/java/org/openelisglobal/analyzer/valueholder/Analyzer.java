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
 * <p>Copyright (C) The Minnesota Department of Health. All Rights Reserved.
 *
 * <p>Contributor(s): CIRG, University of Washington, Seattle WA.
 */
package org.openelisglobal.analyzer.valueholder;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Temporal;
import jakarta.persistence.TemporalType;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.GenericGenerator;
import org.hibernate.annotations.Parameter;
import org.hibernate.annotations.Type;
import org.openelisglobal.common.hibernateConverter.StringListConverter;
import org.openelisglobal.common.valueholder.BaseObject;

@Entity
@Table(name = "analyzer")
@DynamicUpdate
public class Analyzer extends BaseObject<String> {

    private static final long serialVersionUID = 1L;

    @Id
    @Column(name = "ID", precision = 10, scale = 0)
    @GeneratedValue(generator = "analyzer_seq_gen")
    @GenericGenerator(name = "analyzer_seq_gen", strategy = "org.openelisglobal.hibernate.resources.StringSequenceGenerator", parameters = @Parameter(name = "sequence_name", value = "analyzer_seq"))
    @Type(type = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType")
    private String id;

    @Column(name = "name", length = 100)
    private String name;

    @Column(name = "is_active", length = 1)
    private boolean active;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "mapping_id")
    private AnalyzerMapping mapping;

    // Null preserves the configured Bridge for all pre-existing analyzers.
    @Column(name = "bridge_pairing_id", precision = 10, scale = 0)
    @Type(type = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType")
    private String bridgeId;

    public String getBridgeId() {
        return bridgeId;
    }

    public void setBridgeId(String id) {
        this.bridgeId = id;
    }

    @Column(name = "bridge_connection_id", length = 255)
    private String bridgeConnectionId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "latest_activation_record_id")
    private AnalyzerActivationRecord latestActivationRecord;

    @Column(name = "test_unit_ids", columnDefinition = "TEXT")
    @Convert(converter = StringListConverter.class)
    private List<String> testUnitIds = new ArrayList<>();

    @Column(name = "status", length = 20)
    @Enumerated(EnumType.STRING)
    private AnalyzerStatus status = AnalyzerStatus.SETUP;

    @Column(name = "last_activated_date")
    @Temporal(TemporalType.TIMESTAMP)
    private Date lastActivatedDate;

    @Column(name = "fhir_uuid")
    private UUID fhirUuid;

    @Column(name = "sends_results", nullable = false)
    private boolean sendsResults = true;

    @Column(name = "kind_id", precision = 10, scale = 0)
    @Type(type = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType")
    private String kindId;

    @Column(name = "make_model", length = 200)
    private String makeModel;

    @Column(name = "serial_number", length = 100)
    private String serialNumber;

    @Column(name = "asset_tag", length = 100)
    private String assetTag;

    @Column(name = "location", length = 200)
    private String location;

    @Column(name = "used_for_test_ids", columnDefinition = "TEXT")
    @Convert(converter = StringListConverter.class)
    private List<String> usedForTestIds = new ArrayList<>();

    /**
     * False for an instrument whose results are entered by hand (a balance, a
     * pipette): it has no Bridge connection and no mapping, and it never sends a
     * message (OGC-1015 FR-A1).
     */
    public boolean isSendsResults() {
        return sendsResults;
    }

    public void setSendsResults(boolean sendsResults) {
        this.sendsResults = sendsResults;
    }

    /** The INSTRUMENT_KIND dictionary entry; null reads as Analyzer. */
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

    /**
     * The tests an instrument that does not send results is used for. A connected
     * analyzer's tests come from its mapping.
     */
    public List<String> getUsedForTestIds() {
        return usedForTestIds;
    }

    public void setUsedForTestIds(List<String> usedForTestIds) {
        this.usedForTestIds = usedForTestIds != null ? usedForTestIds : new ArrayList<>();
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    /**
     * The mapping revision in force. A newer revision is a draft until it is
     * applied.
     */
    public AnalyzerMapping getMapping() {
        return mapping;
    }

    public void setMapping(AnalyzerMapping mapping) {
        this.mapping = mapping;
    }

    public String getBridgeConnectionId() {
        return bridgeConnectionId;
    }

    public void setBridgeConnectionId(String bridgeConnectionId) {
        this.bridgeConnectionId = bridgeConnectionId;
    }

    public AnalyzerActivationRecord getLatestActivationRecord() {
        return latestActivationRecord;
    }

    public void setLatestActivationRecord(AnalyzerActivationRecord latestActivationRecord) {
        this.latestActivationRecord = latestActivationRecord;
    }

    public AnalyzerProfilePin getPinnedProfile() {
        return mapping == null ? null : mapping.getProfilePin();
    }

    public List<String> getTestUnitIds() {
        return testUnitIds;
    }

    public void setTestUnitIds(List<String> testUnitIds) {
        this.testUnitIds = testUnitIds != null ? testUnitIds : new ArrayList<>();
    }

    public AnalyzerStatus getStatus() {
        return status;
    }

    public void setStatus(AnalyzerStatus status) {
        this.status = status;
    }

    public Date getLastActivatedDate() {
        return lastActivatedDate;
    }

    public void setLastActivatedDate(Date lastActivatedDate) {
        this.lastActivatedDate = lastActivatedDate;
    }

    public UUID getFhirUuid() {
        return fhirUuid;
    }

    public void setFhirUuid(UUID fhirUuid) {
        this.fhirUuid = fhirUuid;
    }

    /**
     * Returns the fhirUuid as a String, or null if not yet assigned. Use
     * {@link #ensureFhirUuid()} to generate and persist a UUID if needed.
     */
    public String getFhirUuidAsString() {
        return fhirUuid != null ? fhirUuid.toString() : null;
    }

    /**
     * Ensures this analyzer has a stable FHIR UUID. If none exists, generates one.
     * Callers should persist the entity after calling this in a write transaction.
     */
    public String ensureFhirUuid() {
        if (fhirUuid == null) {
            fhirUuid = UUID.randomUUID();
        }
        return fhirUuid.toString();
    }

    /** An analyzer's state; stored by name. */
    public enum AnalyzerStatus {
        INACTIVE, SETUP, VALIDATION, ACTIVE, ERROR_PENDING, OFFLINE,
        /**
         * Replaced or out of use: kept with its results and history, hidden from the
         * list by default.
         */
        RETIRED
    }
}
