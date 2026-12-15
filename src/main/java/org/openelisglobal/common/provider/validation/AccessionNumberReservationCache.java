package org.openelisglobal.common.provider.validation;

import java.util.AbstractSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Factory for thread-safe, bounded FIFO reservation sets used to track recently
 * reserved accession numbers between generation and database persistence.
 *
 * <p>
 * Once the active window exceeds {@code maxEntries}, the oldest entry is
 * evicted and a monotonic high-water mark is updated so evicted numbers are
 * never re-issued if database persistence lags behind by more than
 * {@code maxEntries} reservations.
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
        return new BoundedReservationSet(maxEntries);
    }

    private static final class BoundedReservationSet extends AbstractSet<String> {

        private final Map<String, Boolean> fifoMap;
        private String evictedHighWaterMark;

        BoundedReservationSet(int maxEntries) {
            this.fifoMap = new LinkedHashMap<>(16, 0.75f, false) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                    if (size() > maxEntries) {
                        String key = eldest.getKey();
                        if (evictedHighWaterMark == null || compareKeys(key, evictedHighWaterMark) > 0) {
                            evictedHighWaterMark = key;
                        }
                        return true;
                    }
                    return false;
                }
            };
        }

        @Override
        public synchronized boolean add(String value) {
            Objects.requireNonNull(value, "accession number must not be null");
            if (isAtOrBelowEvictedHighWaterMark(value) || fifoMap.containsKey(value)) {
                return false;
            }
            fifoMap.put(value, Boolean.TRUE);
            return true;
        }

        @Override
        public synchronized boolean contains(Object o) {
            if (!(o instanceof String value)) {
                return false;
            }
            return isAtOrBelowEvictedHighWaterMark(value) || fifoMap.containsKey(value);
        }

        @Override
        public synchronized boolean remove(Object o) {
            return fifoMap.remove(o) != null;
        }

        @Override
        public synchronized void clear() {
            fifoMap.clear();
            evictedHighWaterMark = null;
        }

        @Override
        public synchronized int size() {
            return fifoMap.size();
        }

        @Override
        public synchronized Iterator<String> iterator() {
            return Set.copyOf(fifoMap.keySet()).iterator();
        }

        private boolean isAtOrBelowEvictedHighWaterMark(String value) {
            return evictedHighWaterMark != null && compareKeys(value, evictedHighWaterMark) <= 0;
        }

        private static int compareKeys(String a, String b) {
            if (a.length() != b.length() && isAllAsciiDigits(a) && isAllAsciiDigits(b)) {
                return Integer.compare(a.length(), b.length());
            }
            return a.compareTo(b);
        }

        private static boolean isAllAsciiDigits(String s) {
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c < '0' || c > '9') {
                    return false;
                }
            }
            return !s.isEmpty();
        }
    }
}
