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
package org.openelisglobal.common.provider.validation;

import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * Factory and coordination helper for bounded, thread-safe accession
 * reservation sets.
 *
 * <p>
 * When entries beyond {@link #MAX_RESERVED_CACHE_SIZE} are evicted, the highest
 * evicted key per accession namespace is retained as a monotonic floor so stale
 * database maxima never re-issue an evicted pending reservation.
 */
final class AccessionValidatorCache {

    static final int MAX_RESERVED_CACHE_SIZE = 10_000;
    private static final int MAX_FLOOR_NAMESPACES = 128;

    private AccessionValidatorCache() {
    }

    static Set<String> newBoundedReservationSet(Function<String, String> namespaceExtractor) {
        return newBoundedReservationSet(MAX_RESERVED_CACHE_SIZE, namespaceExtractor);
    }

    static Set<String> newBoundedReservationSet(int maxSize, Function<String, String> namespaceExtractor) {
        if (maxSize <= 0) {
            throw new IllegalArgumentException("maxSize must be positive: " + maxSize);
        }
        return new BoundedReservationSet(maxSize, namespaceExtractor);
    }

    static String nextAvailable(Set<String> reservationSet, String initialCandidate, UnaryOperator<String> incrementer,
            boolean reserve) {
        if (reservationSet instanceof BoundedReservationSet bounded) {
            return bounded.nextAvailable(initialCandidate, incrementer, reserve);
        }
        String candidate = initialCandidate;
        if (reserve) {
            while (!reservationSet.add(candidate)) {
                candidate = incrementer.apply(candidate);
            }
        } else {
            while (reservationSet.contains(candidate)) {
                candidate = incrementer.apply(candidate);
            }
        }
        return candidate;
    }

    private static final class BoundedReservationSet extends AbstractSet<String> {

        private final Function<String, String> namespaceExtractor;
        private final Map<String, String> evictedFloors = new LinkedHashMap<>(16, 0.75f, false) {
            private static final long serialVersionUID = 1L;

            @Override
            protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                return size() > MAX_FLOOR_NAMESPACES;
            }
        };
        private final Map<String, Boolean> map;

        private BoundedReservationSet(int maxSize, Function<String, String> namespaceExtractor) {
            this.namespaceExtractor = namespaceExtractor;
            this.map = new LinkedHashMap<>(16, 0.75f, false) {
                private static final long serialVersionUID = 1L;

                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                    if (size() > maxSize) {
                        recordEvicted(eldest.getKey());
                        return true;
                    }
                    return false;
                }
            };
        }

        private void recordEvicted(String key) {
            String namespace = namespaceExtractor.apply(key);
            String existing = evictedFloors.get(namespace);
            if (existing == null || key.compareTo(existing) > 0) {
                evictedFloors.put(namespace, key);
            }
        }

        synchronized String nextAvailable(String initialCandidate, UnaryOperator<String> incrementer, boolean reserve) {
            String candidate = initialCandidate;
            String namespace = namespaceExtractor.apply(candidate);
            String floor = evictedFloors.get(namespace);
            if (floor != null && candidate.compareTo(floor) <= 0) {
                candidate = incrementer.apply(floor);
            }
            while (map.containsKey(candidate)) {
                candidate = incrementer.apply(candidate);
            }
            if (reserve) {
                map.put(candidate, Boolean.TRUE);
            }
            return candidate;
        }

        @Override
        public synchronized int size() {
            return map.size();
        }

        @Override
        public synchronized boolean isEmpty() {
            return map.isEmpty();
        }

        @Override
        public synchronized boolean contains(Object o) {
            return map.containsKey(o);
        }

        @Override
        public synchronized boolean add(String e) {
            return map.put(e, Boolean.TRUE) == null;
        }

        @Override
        public synchronized boolean remove(Object o) {
            return map.remove(o) != null;
        }

        @Override
        public synchronized void clear() {
            map.clear();
            evictedFloors.clear();
        }

        @Override
        public synchronized Iterator<String> iterator() {
            return new ArrayList<>(map.keySet()).iterator();
        }

        @Override
        public synchronized boolean equals(Object o) {
            return super.equals(o);
        }

        @Override
        public synchronized int hashCode() {
            return super.hashCode();
        }

        @Override
        public synchronized String toString() {
            return super.toString();
        }
    }
}
