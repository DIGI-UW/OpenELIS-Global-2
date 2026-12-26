package org.openelisglobal.delivery.service;

import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.notification.valueholder.NotificationChannel;
import org.openelisglobal.person.valueholder.Person;

/**
 * Where a message to a patient or an ordering provider goes on each channel,
 * read from their person record.
 */
public final class RecipientAddresses {

    private RecipientAddresses() {
    }

    /** The patient's email, or their primary phone, then mobile, then work. */
    public static String patientAddress(Person person, NotificationChannel channel) {
        if (person == null) {
            return null;
        }
        if (NotificationChannel.EMAIL.equals(channel)) {
            return blankToNull(person.getEmail());
        }
        return digits(firstFilled(person.getPrimaryPhone(), person.getCellPhone(), person.getWorkPhone()));
    }

    /**
     * The provider's email, or their primary phone, then mobile (OGC-1506 FR-B6),
     * then work, the phone Provider Management and order entry write.
     */
    public static String providerAddress(Person person, NotificationChannel channel) {
        if (person == null) {
            return null;
        }
        if (NotificationChannel.EMAIL.equals(channel)) {
            return blankToNull(person.getEmail());
        }
        return digits(firstFilled(person.getPrimaryPhone(), person.getCellPhone(), person.getWorkPhone()));
    }

    /**
     * The name Sent Messages shows for a patient or provider: "Last, First", with a
     * missing part left out.
     */
    public static String displayName(Person person) {
        if (person == null) {
            return null;
        }
        return (person.getLastName() == null ? "" : person.getLastName() + ", ")
                + (person.getFirstName() == null ? "" : person.getFirstName());
    }

    private static String firstFilled(String... values) {
        for (String value : values) {
            if (!GenericValidator.isBlankOrNull(value)) {
                return value;
            }
        }
        return null;
    }

    /** The number with only its digits and a leading plus kept. */
    private static String digits(String rawPhone) {
        if (rawPhone == null) {
            return null;
        }
        StringBuilder phone = new StringBuilder();
        for (char ch : rawPhone.toCharArray()) {
            if (Character.isDigit(ch) || ch == '+') {
                phone.append(ch);
            }
        }
        return blankToNull(phone.toString());
    }

    private static String blankToNull(String value) {
        return GenericValidator.isBlankOrNull(value) ? null : value;
    }
}
