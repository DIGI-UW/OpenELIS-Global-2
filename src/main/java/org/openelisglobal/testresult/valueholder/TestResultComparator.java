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
 */
package org.openelisglobal.testresult.valueholder;

import java.util.Comparator;
import org.apache.commons.validator.GenericValidator;

public class TestResultComparator implements Comparable {
    String name;

    // You can put the default sorting capability here
    public int compareTo(Object obj) {
        TestResult tr = (TestResult) obj;
        return this.name.compareTo(tr.getValue());
    }

    public static final Comparator VALUE_COMPARATOR = new Comparator() {
        public int compare(Object a, Object b) {
            TestResult tr_a = (TestResult) a;
            TestResult tr_b = (TestResult) b;

            return (((tr_a.getValue()).toLowerCase()).compareTo((tr_b.getValue()).toLowerCase()));
        }
    };

    public static final Comparator<TestResult> SORT_ORDER_COMPARATOR = (o1, o2) -> {
        boolean o1Blank = GenericValidator.isBlankOrNull(o1.getSortOrder());
        boolean o2Blank = GenericValidator.isBlankOrNull(o2.getSortOrder());
        if (o1Blank && o2Blank) {
            return 0;
        }
        if (o1Blank) {
            return 1;
        }
        if (o2Blank) {
            return -1;
        }
        return Integer.compare(Integer.parseInt(o1.getSortOrder()), Integer.parseInt(o2.getSortOrder()));
    };

    public static final Comparator<TestResult> TEST_ID_AND_SORT_ORDER_COMPARATOR = (o1, o2) -> {
        int result = o1.getTest().getId().compareTo(o2.getTest().getId());
        if (result != 0) {
            return result;
        }
        return SORT_ORDER_COMPARATOR.compare(o1, o2);
    };
}
