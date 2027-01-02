package org.openelisglobal.qc.valueholder;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import java.sql.Timestamp;
import java.util.UUID;
import org.hibernate.annotations.Type;
import org.openelisglobal.common.valueholder.BaseObject;

/**
 * QCControlLot represents a specific batch of quality control material with
 * defined statistical characteristics used for instrument QC evaluation.
 */
@Entity
@Table(name = "qc_control_lot")
public class QCControlLot extends BaseObject<String> {

    private static final long serialVersionUID = 1L;

    @Id
    @Column(name = "id", length = 36)
    private String id;

    @Column(name = "fhir_uuid", columnDefinition = "uuid", nullable = false, unique = true)
    private UUID fhirUuid;

    @NotNull
    @Column(name = "product_name", nullable = false, length = 255)
    private String productName;

    @NotNull
    @Column(name = "lot_number", nullable = false, length = 100)
    private String lotNumber;

    @Column(name = "manufacturer", length = 255)
    private String manufacturer;

    @NotNull
    @Column(name = "control_level", nullable = false, length = 50)
    private String controlLevel;

    // testId and instrumentId reference Test.id and Analyzer.id, which are
    // both `String` in Java bridged to a NUMERIC(10,0) SQL column via
    // LIMSStringNumberUserType. Match that pattern here so callers don't
    // need Integer.valueOf(parent.getId()) — per PR #3112 (OGC-346).
    @NotNull
    @Column(name = "test_id", nullable = false)
    @Type(type = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType")
    private String testId;

    @Transient
    private String testName;

    @JsonProperty("testName")
    public String getTestName() {
        return testName;
    }

    public void setTestName(String testName) {
        this.testName = testName;
    }

    // Nullable since OGC-1147: a bench control lot for a manual method has no
    // analyzer to point at. qc-024 dropped the NOT NULL; the Bean Validation
    // @NotNull that used to sit here is enforced by Hibernate on insert, so it had
    // to go too or the relaxed column would still be unreachable. Analyzer lots
    // keep populating it and the FK from qc-008 simply skips the check when NULL.
    @Column(name = "instrument_id")
    @Type(type = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType")
    private String instrumentId;

    @NotNull
    @Column(name = "calculation_method", nullable = false, length = 50)
    private String calculationMethod = "INITIAL_RUNS";

    @Column(name = "initial_runs_count")
    private Integer initialRunsCount = 20;

    @Column(name = "manufacturer_mean", precision = 15, scale = 5)
    private Double manufacturerMean;

    @Column(name = "manufacturer_std_dev", precision = 15, scale = 5)
    private Double manufacturerStdDev;

    @Column(name = "activation_date")
    private Timestamp activationDate;

    @Column(name = "expiration_date")
    private Timestamp expirationDate;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 50)
    private QCControlLotStatus status = QCControlLotStatus.ESTABLISHMENT;

    @Column(name = "sys_user_id", nullable = false)
    private Integer systemUserId;

    @Enumerated(EnumType.STRING)
    @Column(name = "qc_frequency_type", nullable = false, length = 20)
    private QCFrequencyType qcFrequencyType = QCFrequencyType.DAILY;

    @Column(name = "qc_frequency_hours")
    private Integer qcFrequencyHours;

    @Column(name = "shift_definition_hours")
    private Integer shiftDefinitionHours = 8;

    @Column(name = "qc_required", nullable = false)
    private Boolean qcRequired = Boolean.TRUE;

    @PrePersist
    protected void onCreate() {
        if (fhirUuid == null) {
            fhirUuid = UUID.randomUUID();
        }
    }

    public QCControlLot() {
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public void setId(String id) {
        this.id = id;
    }

    public UUID getFhirUuid() {
        return fhirUuid;
    }

    public void setFhirUuid(UUID fhirUuid) {
        this.fhirUuid = fhirUuid;
    }

    public String getProductName() {
        return productName;
    }

    public void setProductName(String productName) {
        this.productName = productName;
    }

    public String getLotNumber() {
        return lotNumber;
    }

    public void setLotNumber(String lotNumber) {
        this.lotNumber = lotNumber;
    }

    public String getManufacturer() {
        return manufacturer;
    }

    public void setManufacturer(String manufacturer) {
        this.manufacturer = manufacturer;
    }

    public String getControlLevel() {
        return controlLevel;
    }

    public void setControlLevel(String controlLevel) {
        this.controlLevel = controlLevel;
    }

    public String getTestId() {
        return testId;
    }

    public void setTestId(String testId) {
        this.testId = testId;
    }

    public String getInstrumentId() {
        return instrumentId;
    }

    public void setInstrumentId(String instrumentId) {
        this.instrumentId = instrumentId;
    }

    public String getCalculationMethod() {
        return calculationMethod;
    }

    public void setCalculationMethod(String calculationMethod) {
        this.calculationMethod = calculationMethod;
    }

    public Integer getInitialRunsCount() {
        return initialRunsCount;
    }

    public void setInitialRunsCount(Integer initialRunsCount) {
        this.initialRunsCount = initialRunsCount;
    }

    public Double getManufacturerMean() {
        return manufacturerMean;
    }

    public void setManufacturerMean(Double manufacturerMean) {
        this.manufacturerMean = manufacturerMean;
    }

    public Double getManufacturerStdDev() {
        return manufacturerStdDev;
    }

    public void setManufacturerStdDev(Double manufacturerStdDev) {
        this.manufacturerStdDev = manufacturerStdDev;
    }

    public Timestamp getActivationDate() {
        return activationDate;
    }

    public void setActivationDate(Timestamp activationDate) {
        this.activationDate = activationDate;
    }

    public Timestamp getExpirationDate() {
        return expirationDate;
    }

    public void setExpirationDate(Timestamp expirationDate) {
        this.expirationDate = expirationDate;
    }

    public QCControlLotStatus getStatus() {
        return status;
    }

    public void setStatus(QCControlLotStatus status) {
        this.status = status;
    }

    // Overload for backward compatibility if string is passed
    public void setStatus(String status) {
        this.status = status != null ? QCControlLotStatus.valueOf(status.toUpperCase()) : null;
    }

    public Integer getSystemUserId() {
        return systemUserId;
    }

    public void setSystemUserId(Integer systemUserId) {
        this.systemUserId = systemUserId;
    }

    public QCFrequencyType getQcFrequencyType() {
        return qcFrequencyType;
    }

    public void setQcFrequencyType(QCFrequencyType qcFrequencyType) {
        this.qcFrequencyType = qcFrequencyType;
    }

    public Integer getQcFrequencyHours() {
        return qcFrequencyHours;
    }

    public void setQcFrequencyHours(Integer qcFrequencyHours) {
        this.qcFrequencyHours = qcFrequencyHours;
    }

    public Integer getShiftDefinitionHours() {
        return shiftDefinitionHours;
    }

    public void setShiftDefinitionHours(Integer shiftDefinitionHours) {
        this.shiftDefinitionHours = shiftDefinitionHours;
    }

    public Boolean getQcRequired() {
        return qcRequired;
    }

    public void setQcRequired(Boolean qcRequired) {
        this.qcRequired = qcRequired;
    }
}
