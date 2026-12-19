package org.openelisglobal.siteinformation.service;

import java.util.Locale;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.siteinformation.valueholder.SiteInformation;
import org.springframework.context.i18n.LocaleContextHolder;

/**
 * The text an administrator sees describing a site-information setting: the
 * message for its instruction key, else the message for its description key,
 * else the stored description. A key with no message falls through to the next
 * source instead of being shown raw.
 */
public final class SiteInformationInstructions {

    private SiteInformationInstructions() {
    }

    public static String describe(SiteInformation siteInformation) {
        String key = messageKey(siteInformation);
        return key == null ? siteInformation.getDescription() : MessageUtil.getMessage(key);
    }

    /**
     * Whether {@link #describe} answers in the request's language rather than in
     * English: its key has a message of its own there. A stored description is
     * English, and a key that language's messages lack is answered with the English
     * text (OGC-556).
     */
    public static boolean isTranslated(SiteInformation siteInformation) {
        Locale locale = LocaleContextHolder.getLocale();
        if (Locale.ENGLISH.getLanguage().equals(locale.getLanguage())) {
            return false;
        }
        String key = messageKey(siteInformation);
        return key != null && !MessageUtil.getMessage(key).equals(MessageUtil.getMessage(key, null, Locale.ENGLISH));
    }

    private static String messageKey(SiteInformation siteInformation) {
        if (MessageUtil.getMessageIfPresent(siteInformation.getInstructionKey()) != null) {
            return siteInformation.getInstructionKey();
        }
        if (MessageUtil.getMessageIfPresent(siteInformation.getDescriptionKey()) != null) {
            return siteInformation.getDescriptionKey();
        }
        return null;
    }
}
