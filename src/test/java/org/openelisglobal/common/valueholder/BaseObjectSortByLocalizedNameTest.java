package org.openelisglobal.common.valueholder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class BaseObjectSortByLocalizedNameTest {

    private static class NamedObject extends BaseObject<String> {
        private static final long serialVersionUID = 1L;
        private String id;
        private final String localizedName;

        NamedObject(String localizedName) {
            this.localizedName = localizedName;
        }

        @Override
        public String getId() {
            return id;
        }

        @Override
        public void setId(String id) {
            this.id = id;
        }

        @Override
        public String getLocalizedName() {
            return localizedName;
        }
    }

    @Test
    public void sortByLocalizedName_sortsNumericPrefixesByIntegerThenLexicographically() {
        List<NamedObject> items = new ArrayList<>(Arrays.asList(new NamedObject("10 Banana"), new NamedObject("2"),
                new NamedObject("10 Apple"), new NamedObject("1"), new NamedObject("Alpha"), new NamedObject("1a")));

        BaseObject.sortByLocalizedName(items);

        List<String> names = items.stream().map(NamedObject::getLocalizedName).toList();
        assertEquals(Arrays.asList("1", "2", "10 Apple", "10 Banana", "1a", "Alpha"), names);
    }

    @Test
    public void sortByLocalizedName_handlesMultipleNullNamesAndNullEntriesWithoutTimSortError() {
        List<NamedObject> items = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            items.add(new NamedObject(null));
            items.add(null);
            items.add(new NamedObject("Item " + i));
        }

        BaseObject.sortByLocalizedName(items);

        assertEquals(60, items.size());
        for (int i = 0; i < 40; i++) {
            NamedObject obj = items.get(i);
            assertNull(obj == null ? null : obj.getLocalizedName());
        }
    }

    @Test
    public void sortByLocalizedName_satisfiesTimSortContractOnMixedNumericAndAlphanumericCycleInputs() {
        // Previously "2" < "10" < "1a" < "2" formed a transitivity cycle and threw
        // IllegalArgumentException: Comparison method violates its general contract.
        List<NamedObject> items = new ArrayList<>();
        String[] cycle = { "2", "10", "1a", "10 Apple", "10 Banana", "10a", null, "Alpha", "1", "20" };
        for (int i = 0; i < 12; i++) {
            for (String s : cycle) {
                items.add(new NamedObject(s));
            }
        }

        BaseObject.sortByLocalizedName(items);

        assertEquals(120, items.size());
        assertNull(items.get(0).getLocalizedName());
        assertEquals("Alpha", items.get(items.size() - 1).getLocalizedName());
    }
}
