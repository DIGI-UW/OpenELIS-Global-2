package org.openelisglobal.odoo.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import org.junit.Test;
import org.openelisglobal.odoo.client.NoOpOdooClient;
import org.openelisglobal.odoo.client.OdooClient;
import org.openelisglobal.odoo.client.OdooConnection;
import org.openelisglobal.odoo.client.RealOdooClient;
import org.openelisglobal.odoo.exception.OdooConnectionException;

public class OdooConnectionConfigTest {

    private final OdooClient odooClient = mock(OdooClient.class);

    @Test
    public void connectsOnceWhenOdooAnswers() {
        OdooConnection connection = new OdooConnectionConfig().realOdooConnection(odooClient);

        assertEquals(RealOdooClient.class, connection.getClass());
        assertTrue(connection.isAvailable());
        verify(odooClient, times(1)).init();
    }

    @Test
    public void fallsBackToNoOpWhenTheConnectionFails() {
        doThrow(new OdooConnectionException("missing field")).when(odooClient).init();

        OdooConnection connection = new OdooConnectionConfig().realOdooConnection(odooClient);

        assertEquals(NoOpOdooClient.class, connection.getClass());
        assertFalse(connection.isAvailable());
    }
}
