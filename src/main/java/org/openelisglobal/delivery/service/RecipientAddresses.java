package org.openelisglobal.delivery.service;

import java.util.ArrayList;
import java.util.List;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.notification.valueholder.NotificationChannel;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.organization.valueholder.ReportEmails;
import org.openelisglobal.person.valueholder.Person;

/**
 * Where a message to a patient, an ordering provider or an order's facility
 * goes on each channel, read from their person or organization record.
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
     * OGC-1506 FR-F1: whether the person has a mobile or work number that
     * {@link #patientAddress} texts when the primary phone is blank.
     */
    public static boolean hasFallbackPhone(Person person) {
        return person != null && digits(firstFilled(person.getCellPhone(), person.getWorkPhone())) != null;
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
     * OGC-1506 FR-B1: where a message to the order's facility goes by email: the
     * facility's report email addresses, then those of the order's ward when the
     * ward is one of the facility's and still active (FR-N6, added rather than
     * replacing), each once. Never the facility's general email.
     */
    public static List<String> facilityEmails(Organization facility, Organization ward) {
        if (facility == null) {
            return List.of();
        }
        List<String> addresses = new ArrayList<>(facility.getReportEmailList());
        if (ward != null && !"N".equals(ward.getIsActive()) && ward.getOrganization() != null
                && facility.getId() != null && facility.getId().equals(ward.getOrganization().getId())) {
            addresses.addAll(ward.getReportEmailList());
        }
        return ReportEmails.distinct(addresses);
    }

    /**
     * OGC-1506 FR-B1: the facility's report SMS or WhatsApp number with only its
     * digits and a leading plus kept; never its general phone.
     */
    public static String facilityPhone(Organization facility) {
        return facility == null ? null : digits(facility.getReportPhone());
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
