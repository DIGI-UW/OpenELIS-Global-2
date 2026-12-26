package org.openelisglobal.odoo.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.MalformedURLException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.xmlrpc.XmlRpcException;
import org.junit.Test;
import org.openelisglobal.odoo.exception.OdooConnectionException;

public class RealOdooClientTest {

    private final OdooClient odooClient = mock(OdooClient.class);

    private final List<Long> delays = new ArrayList<>();

    @Test
    public void connectsOnTheFirstAttemptWithoutWaiting() {
        assertTrue(new RealOdooClient(odooClient, delays::add).isAvailable());

        verify(odooClient, times(1)).init();
        assertEquals(List.of(), delays);
    }

    @Test
    public void connectsAfterTwoFailedCalls() {
        doThrow(callFailed()).doThrow(callFailed()).doNothing().when(odooClient).init();

        assertTrue(new RealOdooClient(odooClient, delays::add).isAvailable());

        verify(odooClient, times(3)).init();
    }

    @Test
    public void givesUpAfterThreeFailedCallsAndWaitsLongerEachTime() {
        doThrow(callFailed()).when(odooClient).init();

        assertFalse(new RealOdooClient(odooClient, delays::add).isAvailable());

        verify(odooClient, times(3)).init();
        assertEquals(2, delays.size());
        assertTrue("first delay " + delays.get(0), delays.get(0) >= 1000 && delays.get(0) < 2000);
        assertTrue("second delay " + delays.get(1), delays.get(1) >= 2000 && delays.get(1) < 3000);
    }

    @Test
    public void doesNotRetryAFailureThatCannotChange() {
        List<RuntimeException> failures = List.of(new OdooConnectionException("missing field"),
                new RuntimeException("bad url", new MalformedURLException("bad url")),
                new ClassCastException("authenticate returned false"));

        for (RuntimeException failure : failures) {
            OdooClient failing = mock(OdooClient.class);
            doThrow(failure).when(failing).init();

            assertFalse(new RealOdooClient(failing, delays::add).isAvailable());

            verify(failing, times(1)).init();
        }
        assertEquals(List.of(), delays);
    }

    @Test
    public void stopsWhenInterruptedAndKeepsTheInterruptFlag() {
        doThrow(callFailed()).when(odooClient).init();

        boolean available = new RealOdooClient(odooClient, millis -> {
            throw new InterruptedException();
        }).isAvailable();

        // interrupted() also clears the flag for the tests that follow
        assertTrue(Thread.interrupted());
        assertFalse(available);
        verify(odooClient, times(1)).init();
    }

    @Test
    public void connectsToAServerThatStartsAnsweringOnTheThirdCall() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        HttpServer server = startServer(calls, 2, "<int>7</int>");
        try {
            assertTrue(new RealOdooClient(clientFor(server), delays::add).isAvailable());

            assertEquals(3, calls.get());
            assertEquals(2, delays.size());
        } finally {
            server.stop(0);
        }
    }

    @Test(timeout = 30_000)
    public void triesAgainWhenTheServerAcceptsTheCallButDoesNotAnswer() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        CountDownLatch testDone = new CountDownLatch(1);
        ExecutorService executor = Executors.newCachedThreadPool();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(executor);
        server.createContext("/xmlrpc/2/common", exchange -> {
            calls.incrementAndGet();
            try {
                testDone.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.close();
        });
        server.start();
        try {
            OdooClient client = clientFor(server);
            client.loginTimeoutMillis = 300;

            assertFalse(new RealOdooClient(client, delays::add).isAvailable());

            assertEquals(3, calls.get());
            assertEquals(2, delays.size());
        } finally {
            testDone.countDown();
            server.stop(0);
            executor.shutdownNow();
        }
    }

    @Test
    public void callsTheServerOnceWhenItRejectsTheCredentials() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        HttpServer server = startServer(calls, 0, "<boolean>0</boolean>");
        try {
            assertFalse(new RealOdooClient(clientFor(server), delays::add).isAvailable());

            assertEquals(1, calls.get());
            assertEquals(List.of(), delays);
        } finally {
            server.stop(0);
        }
    }

    private static RuntimeException callFailed() {
        return new RuntimeException("Cannot authenticate to Odoo server", new XmlRpcException("connection refused"));
    }

    private static OdooClient clientFor(HttpServer server) {
        return new OdooClient("http://127.0.0.1:" + server.getAddress().getPort(), "test-database", "test-user",
                "synthetic-test-password");
    }

    private static HttpServer startServer(AtomicInteger calls, int failures, String value) throws Exception {
        byte[] answer = ("<?xml version=\"1.0\"?><methodResponse><params><param><value>" + value
                + "</value></param></params></methodResponse>").getBytes(StandardCharsets.UTF_8);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/xmlrpc/2/common", exchange -> {
            exchange.getRequestBody().readAllBytes();
            if (calls.incrementAndGet() <= failures) {
                exchange.sendResponseHeaders(503, -1);
            } else {
                exchange.getResponseHeaders().add("Content-Type", "text/xml");
                exchange.sendResponseHeaders(200, answer.length);
                exchange.getResponseBody().write(answer);
            }
            exchange.close();
        });
        server.start();
        return server;
    }
}
