package org.openelisglobal.organization.locations;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;
import org.openelisglobal.organization.locations.LocationsImportApi.Options;

/**
 * The mode and decisions of the import being run on this thread. The
 * organizations loader reads them whether it was reached from the import page,
 * the reload API or start-up; the last two carry no options and get Add &amp;
 * update with no decisions.
 */
public final class LocationsImportContext {

    private static final ThreadLocal<Options> OPTIONS = new ThreadLocal<>();

    private static final ThreadLocal<PendingAreas> PENDING_AREAS = new ThreadLocal<>();

    private static final ThreadLocal<Boolean> WRITING_ROWS = new ThreadLocal<>();

    private LocationsImportContext() {
    }

    public static void set(Options options) {
        OPTIONS.set(options);
    }

    public static Options options() {
        Options options = OPTIONS.get();
        return options == null ? Options.merge() : options;
    }

    /**
     * OGC-1753: the areas the area files of a preview add. The apply loads those
     * files before the organizations file, so the preview of the organizations file
     * finds a parent among them as the apply will.
     */
    public static void setPendingAreas(PendingAreas areas) {
        PENDING_AREAS.set(areas);
    }

    public static PendingAreas pendingAreas() {
        PendingAreas areas = PENDING_AREAS.get();
        return areas == null ? new PendingAreas() : areas;
    }

    public static void clear() {
        OPTIONS.remove();
        PENDING_AREAS.remove();
    }

    /**
     * OGC-1805: runs the writes of an import's rows. Meanwhile a save leaves out
     * what the import does once for the whole file: the pick lists are rebuilt
     * after the last row, and the search for another record of the same name is not
     * made, since the import matches names against its own catalogue. Each of those
     * read every stored organization, once per row.
     */
    public static <T> T writingRows(Supplier<T> writes) {
        Boolean before = WRITING_ROWS.get();
        WRITING_ROWS.set(Boolean.TRUE);
        try {
            return writes.get();
        } finally {
            if (before == null) {
                WRITING_ROWS.remove();
            } else {
                WRITING_ROWS.set(before);
            }
        }
    }

    /** True while {@link #writingRows(Supplier)} runs on this thread. */
    public static boolean writingRows() {
        return Boolean.TRUE.equals(WRITING_ROWS.get());
    }

    /** Areas an import adds, by code and by name, each to the area's name. */
    public static final class PendingAreas {

        private final Map<String, String> byCode = new HashMap<>();

        private final Map<String, String> byName = new HashMap<>();

        public void add(String code, String name) {
            if (code != null && !code.isBlank()) {
                byCode.put(LocationsImportServiceImpl.norm(code), name);
            }
            byName.put(LocationsImportServiceImpl.norm(name), name);
        }

        /** The name of the area added under this code; null if none. */
        public String byCode(String code) {
            return code == null || code.isBlank() ? null : byCode.get(LocationsImportServiceImpl.norm(code));
        }

        /** The name of the area added under this name; null if none. */
        public String byName(String name) {
            return name == null || name.isBlank() ? null : byName.get(LocationsImportServiceImpl.norm(name));
        }
    }
}
