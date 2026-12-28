package org.openelisglobal.delivery.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.openelisglobal.notification.valueholder.NotificationChannel;
import org.openelisglobal.person.valueholder.Person;

/**
 * OGC-1506 FR-B6: a provider is texted at the primary phone, falling back to
 * the mobile number, and then to the work phone, the field the Provider
 * Management page and order entry write.
 */
public class RecipientAddressesTest {

    @Test
    public void providerAddress_textsThePrimaryPhoneFirst() {
        assertEquals("+256700000001", RecipientAddresses
                .providerAddress(person("+256 700 000001", "+256700000002", "+256700000003"), NotificationChannel.SMS));
    }

    @Test
    public void providerAddress_fallsBackToTheMobileNumber() {
        assertEquals("+256700000002", RecipientAddresses
                .providerAddress(person(null, "+256 (700) 000-002", "+256700000003"), NotificationChannel.SMS));
    }

    @Test
    public void providerAddress_fallsBackToTheWorkPhoneTheProviderPageWrites() {
        assertEquals("+256700000003",
                RecipientAddresses.providerAddress(person(" ", null, "+256 700 000003"), NotificationChannel.SMS));
    }

    @Test
    public void providerAddress_hasNoNumberWhenNoPhoneIsFilled() {
        assertNull(RecipientAddresses.providerAddress(person(null, "", null), NotificationChannel.SMS));
    }

    @Test
    public void hasFallbackPhone_findsAMobileOrWorkNumberTheSenderFallsBackTo() {
        assertTrue(RecipientAddresses.hasFallbackPhone(person(null, "+256 700 000002", null)));
        assertTrue(RecipientAddresses.hasFallbackPhone(person(null, " ", "+256700000003")));
    }

    @Test
    public void hasFallbackPhone_ignoresThePrimaryPhoneTheOrderFormEdits() {
        assertFalse(RecipientAddresses.hasFallbackPhone(person("+256700000001", null, "")));
        assertFalse(RecipientAddresses.hasFallbackPhone(null));
    }

    private static Person person(String primaryPhone, String cellPhone, String workPhone) {
        Person person = new Person();
        person.setPrimaryPhone(primaryPhone);
        person.setCellPhone(cellPhone);
        person.setWorkPhone(workPhone);
        return person;
    }
}
