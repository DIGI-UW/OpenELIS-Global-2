package org.openelisglobal.configuration.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Per-thread state of the catalog import that is running: the import run the
 * handlers write their unresolved references against, and the references a
 * lookup failed on since the last flush. Handlers run rows in their own
 * transactions, so a reference noticed inside a row is kept here and written
 * once the row's transaction has ended.
 */
public final class ImportRunContext {

    /**
     * A lookup the catalog could not satisfy: what kind of thing, spelled how,
     * where.
     */
    public record PendingReference(String referenceType, String referenceValue, String context) {
    }

    private static final ThreadLocal<String> RUN_ID = new ThreadLocal<>();
    private static final ThreadLocal<List<PendingReference>> PENDING = ThreadLocal.withInitial(ArrayList::new);
    private static final ThreadLocal<Boolean> PREVIEW = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final ThreadLocal<Set<String>> PREVIEWED_ANSWERS = ThreadLocal.withInitial(HashSet::new);

    private ImportRunContext() {
    }

    public static void setRunId(String runId) {
        if (runId == null) {
            RUN_ID.remove();
        } else {
            RUN_ID.set(runId);
        }
    }

    public static String getRunId() {
        return RUN_ID.get();
    }

    public static void addPending(String referenceType, String referenceValue, String context) {
        PENDING.get().add(new PendingReference(referenceType, referenceValue, context));
    }

    /** Hands over and clears the references noticed since the last call. */
    public static List<PendingReference> drainPending() {
        List<PendingReference> pending = new ArrayList<>(PENDING.get());
        PENDING.get().clear();
        return pending;
    }

    public static void clearPending() {
        PENDING.get().clear();
    }

    /**
     * Marks the current thread as running a preview: what it notices is reported,
     * never recorded (OGC-1466).
     */
    public static void setPreview(boolean preview) {
        if (preview) {
            PREVIEW.set(Boolean.TRUE);
        } else {
            PREVIEW.remove();
        }
    }

    public static boolean isPreview() {
        return PREVIEW.get();
    }

    /**
     * Notes an answer a dictionaries file of the running preview adds. Each file of
     * a preview is rolled back before the next one runs, so an answer-terminology
     * file of the same upload finds its new answers here, as the apply finds them
     * in the database (OGC-1686). The import run forgets them when it starts and
     * when it finishes.
     */
    public static void notePreviewedAnswer(String category, String dictEntry) {
        PREVIEWED_ANSWERS.get().add(answerKey(category, dictEntry));
    }

    /** Whether a dictionaries file of the running preview adds this answer. */
    public static boolean isPreviewedAnswer(String category, String dictEntry) {
        return PREVIEWED_ANSWERS.get().contains(answerKey(category, dictEntry));
    }

    private static String answerKey(String category, String dictEntry) {
        return category + "\u0000" + dictEntry;
    }

    public static void clear() {
        RUN_ID.remove();
        PENDING.remove();
        PREVIEW.remove();
        PREVIEWED_ANSWERS.remove();
    }
}
