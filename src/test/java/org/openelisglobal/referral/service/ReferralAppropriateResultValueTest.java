package org.openelisglobal.referral.service;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.result.valueholder.Result;
import org.springframework.test.util.ReflectionTestUtils;

public class ReferralAppropriateResultValueTest {

    @Test
    public void referralService_multiSelectChecksSubResultValueNotFirstResult() {
        DictionaryService dictionaryService = mock(DictionaryService.class);
        ReferralServiceImpl service = new ReferralServiceImpl();
        ReflectionTestUtils.setField(service, "dictionaryService", dictionaryService);

        Dictionary positive = mockDictionary("101", "Positive");
        when(dictionaryService.get("101")).thenReturn(positive);

        Result firstEmpty = multiSelectResult("0");
        Result secondValid = multiSelectResult("101");

        String value = service.getAppropriateResultValue(Arrays.asList(firstEmpty, secondValid));

        assertEquals("Positive", value);
        verify(dictionaryService, never()).get("0");
    }

    @Test
    public void referralService_multiSelectSkipsBlankZeroAndMissingDictionaryEntries() {
        DictionaryService dictionaryService = mock(DictionaryService.class);
        ReferralServiceImpl service = new ReferralServiceImpl();
        ReflectionTestUtils.setField(service, "dictionaryService", dictionaryService);

        Dictionary alpha = mockDictionary("10", "Alpha");
        Dictionary beta = mockDictionary("20", "Beta");
        when(dictionaryService.get("10")).thenReturn(alpha);
        when(dictionaryService.get("999")).thenReturn(null);
        when(dictionaryService.get("20")).thenReturn(beta);

        String value = service.getAppropriateResultValue(Arrays.asList(multiSelectResult("10"), multiSelectResult(""),
                multiSelectResult("0"), multiSelectResult("999"), multiSelectResult("20")));

        assertEquals("Alpha, Beta", value);
        verify(dictionaryService, never()).get("");
        verify(dictionaryService, never()).get("0");
    }

    @Test
    public void referralItemService_multiSelectSkipsBlankZeroAndMissingDictionaryEntries() {
        DictionaryService dictionaryService = mock(DictionaryService.class);
        ReferralItemServiceImpl service = new ReferralItemServiceImpl();
        ReflectionTestUtils.setField(service, "dictionaryService", dictionaryService);

        Dictionary alpha = mockDictionary("10", "Alpha");
        Dictionary beta = mockDictionary("20", "Beta");
        when(dictionaryService.get("10")).thenReturn(alpha);
        when(dictionaryService.get("999")).thenReturn(null);
        when(dictionaryService.get("20")).thenReturn(beta);

        String value = service.getAppropriateResultValue(Arrays.asList(multiSelectResult("0"), multiSelectResult("10"),
                multiSelectResult("999"), multiSelectResult(""), multiSelectResult("20")));

        assertEquals("Alpha, Beta", value);
        verify(dictionaryService, never()).get("0");
        verify(dictionaryService, never()).get("");
    }

    @Test
    public void referralItemService_dictionarySkipsZeroValue() {
        DictionaryService dictionaryService = mock(DictionaryService.class);
        ReferralItemServiceImpl service = new ReferralItemServiceImpl();
        ReflectionTestUtils.setField(service, "dictionaryService", dictionaryService);

        Result zeroDict = new Result();
        zeroDict.setResultType("D");
        zeroDict.setValue("0");

        String value = service.getAppropriateResultValue(Collections.singletonList(zeroDict));

        assertEquals("", value);
        verify(dictionaryService, never()).get("0");
    }

    private Result multiSelectResult(String value) {
        Result result = new Result();
        result.setResultType("M");
        result.setValue(value);
        return result;
    }

    private Dictionary mockDictionary(String id, String localizedName) {
        Dictionary dictionary = mock(Dictionary.class);
        when(dictionary.getId()).thenReturn(id);
        when(dictionary.getLocalizedName()).thenReturn(localizedName);
        return dictionary;
    }
}
