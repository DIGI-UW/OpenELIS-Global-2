package org.openelisglobal.analyzer.service;

import com.fasterxml.jackson.databind.JsonNode;

public interface BridgeProfileManagementService {

    /** The same operations on a named Bridge. */
    BridgeProfileManagementService remote(String bridgeId);

    JsonNode createDraft(String displayName, String actor);

    JsonNode getDraft(String draftId);

    /** Every Bridge-owned draft; the Bridge does not page. */
    JsonNode listDrafts();

    /** Discards a draft that was never published, freeing its display name. */
    void deleteDraft(String draftId);

    JsonNode getControlRecognition(String draftId);

    JsonNode updateDraft(String draftId, JsonNode profile, String actor);

    JsonNode updateControlRecognition(String draftId, AnalyzerControlRecognitionUpdate update, String actor);

    JsonNode publishDraft(String draftId, String actor);

    JsonNode updateShared(String profileId, int sourceRevision, String actor);

    JsonNode duplicate(String profileId, int sourceRevision, String displayName, String actor);

    JsonNode deactivate(String profileId, String actor);

    JsonNode reactivate(String profileId, String actor);

    JsonNode history(String profileId);
}
