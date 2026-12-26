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
 * <p>Copyright (C) CIRG, University of Washington, Seattle WA. All Rights Reserved.
 */
package org.openelisglobal.requester.valueholder;

import org.openelisglobal.common.valueholder.BaseObject;

public class SampleRequester extends BaseObject<String> {

    private static final long serialVersionUID = 1L;

    private String id;
    private long sampleId;
    private long requesterId;
    private long requesterTypeId;
    private String contactPhone;
    private String contactFax;
    private String contactEmail;

    public long getSampleId() {
        return sampleId;
    }

    public void setSampleId(long sampleId) {
        this.sampleId = sampleId;
    }

    /*
     * public void setSampleId(String sampleId) { this.sampleId =
     * Long.parseLong(sampleId); }
     */
    public long getRequesterId() {
        return requesterId;
    }

    public void setRequesterId(long requesterId) {
        this.requesterId = requesterId;
    }

    public void setRequesterId(String requesterId) {
        this.requesterId = Long.parseLong(requesterId);
    }

    public long getRequesterTypeId() {
        return requesterTypeId;
    }

    public void setRequesterTypeId(long requesterTypeId) {
        this.requesterTypeId = requesterTypeId;
    }

    public void setRequesterTypeId(String requesterTypeId) {
        this.requesterTypeId = Long.parseLong(requesterTypeId);
    }

    /**
     * OGC-1506 FR-B8: on an order's link to its referring site, a phone typed at
     * order entry for this order only. Null when the order uses the site's own.
     */
    public String getContactPhone() {
        return contactPhone;
    }

    public void setContactPhone(String contactPhone) {
        this.contactPhone = contactPhone;
    }

    /** The fax typed for this order only; null when the order uses the site's. */
    public String getContactFax() {
        return contactFax;
    }

    public void setContactFax(String contactFax) {
        this.contactFax = contactFax;
    }

    /** The email typed for this order only; null when the order uses the site's. */
    public String getContactEmail() {
        return contactEmail;
    }

    public void setContactEmail(String contactEmail) {
        this.contactEmail = contactEmail;
    }

    /**
     * Points the link at another requester. A phone, fax or email typed for this
     * order belongs to the site it was typed for, so moving the link drops them and
     * the new site's own apply (OGC-1506 FR-B8). Pointing it at the same requester
     * keeps them.
     */
    public void moveTo(String newRequesterId) {
        if (!String.valueOf(requesterId).equals(newRequesterId)) {
            contactPhone = null;
            contactFax = null;
            contactEmail = null;
        }
        setRequesterId(newRequesterId);
    }

    /**
     * A detached copy of the row as it stands, for the audit trail to compare a
     * change against ({@code updateAgainst}). The session's own instance already
     * holds the change by the time the update reads the stored state, so without
     * this copy a change leaves no history row.
     */
    public SampleRequester storedCopy() {
        SampleRequester copy = new SampleRequester();
        copy.setId(id);
        copy.setSampleId(sampleId);
        copy.setRequesterId(requesterId);
        copy.setRequesterTypeId(requesterTypeId);
        copy.setContactPhone(contactPhone);
        copy.setContactFax(contactFax);
        copy.setContactEmail(contactEmail);
        copy.setLastupdated(getLastupdated());
        return copy;
    }

    @Override
    public boolean equals(Object obj) {
        if (obj == this) {
            return true;
        }
        if (obj == null) {
            return false;
        }
        if (!(obj instanceof SampleRequester)) {
            return false;
        }
        SampleRequester sr = (SampleRequester) obj;
        return sr.requesterId == requesterId && sr.requesterTypeId == requesterTypeId && sr.sampleId == sampleId;
    }

    @Override
    public int hashCode() {
        int hash = 0;
        hash = 31 * hash + (int) requesterId;
        hash = 31 * hash + (int) requesterTypeId;
        hash = 31 * hash + (int) sampleId;
        return hash;
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public void setId(String id) {
        this.id = id;
    }
}
