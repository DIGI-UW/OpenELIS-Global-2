package org.openelisglobal.notifications.service;

import java.util.List;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.notifications.entity.Notification;

/** The text of a header notice that lists entries, such as lab numbers. */
public final class NoticeText {

    private NoticeText() {
    }

    /**
     * The prefix followed by the entries, comma separated. When they do not all fit
     * the notice's column, as many whole entries as fit are named and the rest are
     * counted ("and 3 more"), so a notice never ends inside an entry and always
     * says how many it left out. A prefix too long for even the count is left for
     * the notice to cut.
     */
    public static String listing(String prefix, List<String> entries) {
        String all = prefix + String.join(", ", entries);
        if (all.length() <= Notification.MESSAGE_LENGTH) {
            return all;
        }
        for (int named = entries.size() - 1; named >= 0; named--) {
            String rest = MessageUtil.getMessage("notification.list.more", new Object[] { entries.size() - named });
            String text = prefix + String.join(", ", entries.subList(0, named)) + (named == 0 ? "" : " ") + rest;
            if (text.length() <= Notification.MESSAGE_LENGTH) {
                return text;
            }
        }
        return all;
    }
}
