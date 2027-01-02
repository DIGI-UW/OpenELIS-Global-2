package org.openelisglobal.analyzer.valueholder;

import jakarta.persistence.Basic;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import org.hibernate.annotations.Type;
import org.openelisglobal.common.valueholder.BaseObject;

/**
 * The certificate PDF of one maintenance event (OGC-1015 FR-B4), keyed by the
 * event. Kept apart from the event so listing events never reads file bytes.
 */
@Entity
@Table(name = "analyzer_maintenance_certificate", schema = "clinlims")
public class AnalyzerMaintenanceCertificate extends BaseObject<String> {

    private static final long serialVersionUID = 1L;

    private static final String NUMBER_TYPE = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType";

    @Id
    @Column(name = "event_id", precision = 10, scale = 0)
    @Type(type = NUMBER_TYPE)
    private String id;

    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    @Column(name = "file_size_bytes", nullable = false)
    private long fileSizeBytes;

    @Basic(fetch = FetchType.LAZY)
    @Column(name = "file_content", nullable = false, columnDefinition = "BYTEA")
    private byte[] fileContent;

    @Column(name = "uploaded_by_user_id", nullable = false, precision = 10, scale = 0)
    @Type(type = NUMBER_TYPE)
    private String uploadedByUserId;

    @Column(name = "uploaded_at", nullable = false)
    private OffsetDateTime uploadedAt;

    @Override
    public String getId() {
        return id;
    }

    @Override
    public void setId(String id) {
        this.id = id;
    }

    public String getContentType() {
        return contentType;
    }

    public void setContentType(String contentType) {
        this.contentType = contentType;
    }

    public long getFileSizeBytes() {
        return fileSizeBytes;
    }

    public void setFileSizeBytes(long fileSizeBytes) {
        this.fileSizeBytes = fileSizeBytes;
    }

    public byte[] getFileContent() {
        return fileContent;
    }

    public void setFileContent(byte[] fileContent) {
        this.fileContent = fileContent;
    }

    public String getUploadedByUserId() {
        return uploadedByUserId;
    }

    public void setUploadedByUserId(String uploadedByUserId) {
        this.uploadedByUserId = uploadedByUserId;
    }

    public OffsetDateTime getUploadedAt() {
        return uploadedAt;
    }

    public void setUploadedAt(OffsetDateTime uploadedAt) {
        this.uploadedAt = uploadedAt;
    }
}
