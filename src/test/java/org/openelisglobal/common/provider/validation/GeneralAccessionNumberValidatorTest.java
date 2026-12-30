package org.openelisglobal.common.provider.validation;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import org.junit.Test;

/**
 * A refused lab number is explained once per thing to say. With a pre-print
 * series active beside the main one, a number in use read the main series'
 * "invalid or in use, the next valid number is ..." and then the same sentence
 * again without the number (OGC-1239).
 */
public class GeneralAccessionNumberValidatorTest {

    private static final String GENERIC = "Invalid accession number. It is either not formated correctly or it"
            + " already is in use.";
    private static final String WITH_NEXT = GENERIC + " The next valid number is DEV01260000000000321";

    @Test
    public void aSentenceAnotherSeriesAlreadySaysIsNotRepeated() {
        assertEquals(WITH_NEXT + "\n  \n",
                GeneralAccessionNumberValidator.joinMessages(Arrays.asList(WITH_NEXT, GENERIC)));
        assertEquals(WITH_NEXT + "\n  \n",
                GeneralAccessionNumberValidator.joinMessages(Arrays.asList(GENERIC, WITH_NEXT)));
    }

    @Test
    public void theSameSentenceFromTwoSeriesIsSaidOnce() {
        assertEquals(GENERIC + "\n  \n", GeneralAccessionNumberValidator.joinMessages(Arrays.asList(GENERIC, GENERIC)));
    }

    @Test
    public void differentExplanationsAreAllKept() {
        String length = "Accession number must be 20 characters";
        assertEquals(WITH_NEXT + "\n  \n" + length + "\n  \n",
                GeneralAccessionNumberValidator.joinMessages(Arrays.asList(WITH_NEXT, length)));
    }

    @Test
    public void aSeriesWithNothingToSayAddsNothing() {
        assertEquals(GENERIC + "\n  \n",
                GeneralAccessionNumberValidator.joinMessages(Arrays.asList(null, "", GENERIC)));
        assertEquals("", GeneralAccessionNumberValidator.joinMessages(Arrays.asList(null, "")));
    }
}
