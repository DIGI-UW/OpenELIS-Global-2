package org.openelisglobal.common.rest;

import static org.junit.Assert.assertEquals;

import java.util.List;
import java.util.stream.Collectors;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.util.IdValuePair;

public class DisplayListControllerSampleItemStatusTypesTest extends BaseWebContextSensitiveTest {

    @Test
    public void offersEveryStatusTheStorageFilterAccepts() {
        List<String> ids = new DisplayListController().getSampleItemStatusTypes().stream().map(IdValuePair::getId)
                .collect(Collectors.toList());

        assertEquals(List.of("", "active", "disposed", "cancelled", "rejected"), ids);
    }
}
