package org.openelisglobal.organization.locations;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.Test;

/**
 * OGC-1805: the rename suggestion's score is worked out with a distance that
 * stops once two names are too far apart to pass as the same spelling. These
 * tests hold it to the score a full edit distance gives, so the faster check
 * suggests exactly the renames it suggested before (FR-F12).
 */
public class RenameScoreTest {

    private static final String[] PLACES = { "gerehu", "kaugere", "tokarara", "boroko", "waigani", "kila", "hohola",
            "badili", "koki", "gordons", "morata", "erima", "butibam", "kamkumung", "wewak", "kimbe", "alotau" };

    private static final String[] GENERIC = { "health centre", "clinic", "aid post", "urban clinic",
            "sub health centre", "district hospital", "hc", "health center" };

    private static double fullScore(String a, String b) {
        LocationsImportServiceImpl.NameWords wordsA = LocationsImportServiceImpl.NameWords.of(a);
        LocationsImportServiceImpl.NameWords wordsB = LocationsImportServiceImpl.NameWords.of(b);
        int longer = Math.max(1, Math.max(a.length(), b.length()));
        double spelling = (double) Math.abs(a.length() - b.length()) / longer > 0.15 ? 0
                : 1 - (double) fullDistance(a, b) / longer;
        if (!wordsA.distinctive().isEmpty() && wordsA.distinctive().equals(wordsB.distinctive())) {
            return Math.max(spelling, 0.9);
        }
        if (!wordsA.distinctive().isEmpty() && !wordsB.distinctive().isEmpty()
                && wordsA.generic().equals(wordsB.generic()) && (wordsA.distinctive().containsAll(wordsB.distinctive())
                        || wordsB.distinctive().containsAll(wordsA.distinctive()))) {
            return Math.max(spelling, 0.86);
        }
        return spelling >= 0.85 ? spelling : 0;
    }

    private static int fullDistance(String a, String b) {
        int[][] d = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) {
            d[i][0] = i;
        }
        for (int j = 0; j <= b.length(); j++) {
            d[0][j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost);
            }
        }
        return d[a.length()][b.length()];
    }

    private static double score(String a, String b) {
        return LocationsImportServiceImpl.renameScore(a, LocationsImportServiceImpl.NameWords.of(a), b,
                LocationsImportServiceImpl.NameWords.of(b));
    }

    private static String edit(String name, Random random, int edits) {
        StringBuilder text = new StringBuilder(name);
        for (int e = 0; e < edits; e++) {
            int at = random.nextInt(text.length() + 1);
            char letter = (char) ('a' + random.nextInt(26));
            switch (random.nextInt(3)) {
            case 0 -> text.insert(at, letter);
            case 1 -> {
                if (at < text.length()) {
                    text.deleteCharAt(at);
                }
            }
            default -> {
                if (at < text.length()) {
                    text.setCharAt(at, letter);
                }
            }
            }
        }
        return text.toString();
    }

    private static List<String[]> pairs() {
        Random random = new Random(1805);
        List<String[]> pairs = new ArrayList<>();
        for (int i = 0; i < 4000; i++) {
            String place = PLACES[random.nextInt(PLACES.length)];
            String generic = GENERIC[random.nextInt(GENERIC.length)];
            String name = place + " " + generic + (random.nextBoolean() ? "" : " " + random.nextInt(300));
            String other;
            switch (random.nextInt(4)) {
            case 0 -> other = edit(name, random, random.nextInt(8));
            case 1 -> other = PLACES[random.nextInt(PLACES.length)] + " " + generic;
            case 2 -> other = place + " " + GENERIC[random.nextInt(GENERIC.length)];
            default -> other = "walk1805 seed clinic " + random.nextInt(5000);
            }
            pairs.add(new String[] { name, other });
        }
        return pairs;
    }

    @Test
    public void everyScoreMatchesTheFullEditDistance() {
        int renames = 0;
        for (String[] pair : pairs()) {
            double expected = fullScore(pair[0], pair[1]);
            assertEquals("'" + pair[0] + "' against '" + pair[1] + "'", expected, score(pair[0], pair[1]), 0.0);
            assertEquals("'" + pair[1] + "' against '" + pair[0] + "'", fullScore(pair[1], pair[0]),
                    score(pair[1], pair[0]), 0.0);
            if (expected > 0) {
                renames++;
            }
        }
        assertTrue("the pairs include renames to suggest, found " + renames, renames > 500);
    }

    @Test
    public void aNameSpelledNearlyTheSameIsARename_andSharingOnlyGenericWordsIsNot() {
        assertEquals(1 - 1.0 / 20, score("gerehu health centre", "gerehu health centr"), 1e-9);
        assertEquals(0.0, score("gerehu health centre", "kaugere health centre"), 0.0);
        assertEquals(0.86, score("tokarara clinic", "tokarara urban clinic"), 0.0);
        assertEquals(0.0, score("kila aid post", "walk-in clinic kila"), 0.0);
        assertEquals(0.0, score("walk1805 seed clinic 1234", "walk1805 preview clinic 12"), 0.0);
    }
}
