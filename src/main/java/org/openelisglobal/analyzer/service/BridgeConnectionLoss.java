package org.openelisglobal.analyzer.service;

/**
 * Whether a failed connection read means the Bridge itself holds no connection
 * under that ID: it answered not found, and its profile catalog reads at the
 * same address, so the answer did not come from an outage or a wrong address.
 * Nothing can receive under such a connection, and it never runs again.
 */
final class BridgeConnectionLoss {

    static final String NOT_FOUND = "analyzer.bridge.connection.notFound";

    private BridgeConnectionLoss() {
    }

    static boolean confirmed(BridgeAnalyzerConnectionException failure, BridgeProfileCatalogService catalogs,
            String bridgeId) {
        if (!NOT_FOUND.equals(failure.messageKey())) {
            return false;
        }
        try {
            (bridgeId == null ? catalogs : catalogs.remote(bridgeId)).getCatalog();
            return true;
        } catch (BridgeProfileCatalogException | IllegalArgumentException unreadable) {
            return false;
        }
    }
}
