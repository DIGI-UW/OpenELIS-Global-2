package org.openelisglobal.common.provider.validation;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Factory for thread-safe, bounded LRU sets used to track recently reserved
 * accession numbers between generation and database persistence.
 */
final class AccessionNumberReservationCache {

    static final int MAX_REQUESTED_NUMBERS = 10_000;

    private AccessionNumberReservationCache() {
    }

    static Set<String> newBoundedSet() {
        return newBoundedSet(MAX_REQUESTED_NUMBERS);
    }

    static Set<String> newBoundedSet(int maxEntries) {
        if (maxEntries <= 0) {
            throw new IllegalArgumentException("maxEntries must be positive: " + maxEntries);
        }
        Map<String, Boolean> lruMap = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                return size() > maxEntries;
            }
        };
        return Collections.synchronizedSet(Collections.newSetFromMap(lruMap));
    }
}
