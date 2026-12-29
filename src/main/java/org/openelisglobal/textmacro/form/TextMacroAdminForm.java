package org.openelisglobal.textmacro.form;

import java.sql.Timestamp;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class TextMacroAdminForm {
    public String id;
    public String code;
    public String expansionText;
    public String category;
    public Set<String> contexts = new LinkedHashSet<>();
    public boolean active = true;
    public Timestamp lastupdated;
    public String source;
    public String packageName;
    public String packageVersion;
    /**
     * Other categories that already use this code, returned on save. A field
     * offering two of them opens the list for the code instead of expanding it.
     */
    public List<String> sharedCodeCategories = List.of();
}
