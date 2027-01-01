package org.openelisglobal.analyzer.form;

import jakarta.validation.constraints.Size;

/**
 * The note of a take out of service (required) or a return to service
 * (optional), kept in the note table against the instrument (OGC-1015 FR-D3).
 */
public class ServiceStatusNoteRequest {

    @Size(max = 1000)
    private String note;

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }
}
