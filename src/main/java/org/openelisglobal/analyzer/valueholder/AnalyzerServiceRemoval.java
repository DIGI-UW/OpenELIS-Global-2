package org.openelisglobal.analyzer.valueholder;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import org.hibernate.annotations.GenericGenerator;
import org.hibernate.annotations.Parameter;
import org.hibernate.annotations.Type;
import org.openelisglobal.common.valueholder.BaseObject;

/**
 * An instrument a user took out of service by hand (OGC-1015 FR-D3), with the
 * note that says why, open until a user returns it to service. Returning it
 * clears only this reason.
 */
@Entity
@Table(name = "analyzer_service_removal", schema = "clinlims")
public class AnalyzerServiceRemoval extends BaseObject<String> {

    private static final long serialVersionUID = 1L;

    private static final String NUMBER_TYPE = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType";

    @Id
    @Column(name = "id", precision = 10, scale = 0)
    @GeneratedValue(generator = "analyzer_service_removal_seq_gen")
    @GenericGenerator(name = "analyzer_service_removal_seq_gen", strategy = "org.openelisglobal.hibernate.resources.StringSequenceGenerator", parameters = @Parameter(name = "sequence_name", value = "analyzer_service_removal_seq"))
    @Type(type = NUMBER_TYPE)
    private String id;

    @Column(name = "analyzer_id", nullable = false, precision = 10, scale = 0)
    @Type(type = NUMBER_TYPE)
    private String analyzerId;

    @Column(name = "taken_out_by_user_id", nullable = false, precision = 10, scale = 0)
    @Type(type = NUMBER_TYPE)
    private String takenOutByUserId;

    @Column(name = "taken_out_at", nullable = false)
    private OffsetDateTime takenOutAt;

    @Column(name = "note_id", precision = 10, scale = 0)
    @Type(type = NUMBER_TYPE)
    private String noteId;

    @Column(name = "returned_by_user_id", precision = 10, scale = 0)
    @Type(type = NUMBER_TYPE)
    private String returnedByUserId;

    @Column(name = "returned_at")
    private OffsetDateTime returnedAt;

    @Column(name = "return_note_id", precision = 10, scale = 0)
    @Type(type = NUMBER_TYPE)
    private String returnNoteId;

    @Override
    public String getId() {
        return id;
    }

    @Override
    public void setId(String id) {
        this.id = id;
    }

    public String getAnalyzerId() {
        return analyzerId;
    }

    public void setAnalyzerId(String analyzerId) {
        this.analyzerId = analyzerId;
    }

    public String getTakenOutByUserId() {
        return takenOutByUserId;
    }

    public void setTakenOutByUserId(String takenOutByUserId) {
        this.takenOutByUserId = takenOutByUserId;
    }

    public OffsetDateTime getTakenOutAt() {
        return takenOutAt;
    }

    public void setTakenOutAt(OffsetDateTime takenOutAt) {
        this.takenOutAt = takenOutAt;
    }

    public String getNoteId() {
        return noteId;
    }

    public void setNoteId(String noteId) {
        this.noteId = noteId;
    }

    public String getReturnedByUserId() {
        return returnedByUserId;
    }

    public void setReturnedByUserId(String returnedByUserId) {
        this.returnedByUserId = returnedByUserId;
    }

    public OffsetDateTime getReturnedAt() {
        return returnedAt;
    }

    public void setReturnedAt(OffsetDateTime returnedAt) {
        this.returnedAt = returnedAt;
    }

    public String getReturnNoteId() {
        return returnNoteId;
    }

    public void setReturnNoteId(String returnNoteId) {
        this.returnNoteId = returnNoteId;
    }
}
