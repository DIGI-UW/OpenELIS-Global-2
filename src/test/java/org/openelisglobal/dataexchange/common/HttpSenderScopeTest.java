package org.openelisglobal.dataexchange.common;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import org.apache.http.HttpStatus;
import org.apache.http.HttpVersion;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.message.BasicStatusLine;
import org.apache.http.util.EntityUtils;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

public class HttpSenderScopeTest {

    private CloseableHttpClient httpClient;
    private CloseableHttpResponse okResponse;
    private AnnotationConfigApplicationContext context;

    @Before
    public void setUp() {
        httpClient = mock(CloseableHttpClient.class);
        okResponse = mock(CloseableHttpResponse.class);
        when(okResponse.getStatusLine()).thenReturn(new BasicStatusLine(HttpVersion.HTTP_1_1, HttpStatus.SC_OK, "OK"));

        context = new AnnotationConfigApplicationContext();
        context.registerBean(CloseableHttpClient.class, () -> httpClient);
        context.register(HttpPostSender.class, HttpGetSender.class);
        context.refresh();
    }

    @After
    public void tearDown() {
        context.close();
    }

    @Test
    public void httpPostSender_failedSendDoesNotReportStatusOfEarlierSend() throws IOException {
        when(httpClient.execute(isA(HttpPost.class))).thenReturn(okResponse)
                .thenThrow(new IOException("connection refused"));

        HttpPostSender delivered = postSender("report-1");
        assertTrue(delivered.sendMessage());
        assertEquals(HttpStatus.SC_OK, delivered.getSendResponse());

        HttpPostSender failed = postSender("report-2");
        assertFalse(failed.sendMessage());
        assertNotEquals(HttpStatus.SC_OK, failed.getSendResponse());
    }

    @Test
    public void httpGetSender_failedSendDoesNotReportStatusOfEarlierSend() throws IOException {
        when(httpClient.execute(isA(HttpGet.class))).thenReturn(okResponse)
                .thenThrow(new IOException("connection refused"));

        HttpGetSender delivered = context.getBean(HttpGetSender.class);
        delivered.setURI("https://example.org/health");
        assertTrue(delivered.sendMessage());
        assertEquals(HttpStatus.SC_OK, delivered.getSendResponse());

        HttpGetSender failed = context.getBean(HttpGetSender.class);
        failed.setURI("https://example.org/health");
        assertFalse(failed.sendMessage());
        assertNotEquals(HttpStatus.SC_OK, failed.getSendResponse());
    }

    @Test
    public void httpPostSender_keepsItsMessageWhenAnotherSendIsPrepared() throws IOException {
        when(httpClient.execute(isA(HttpPost.class))).thenReturn(okResponse);

        HttpPostSender first = postSender("report-1");
        postSender("report-2");
        assertTrue(first.sendMessage());

        ArgumentCaptor<HttpPost> request = ArgumentCaptor.forClass(HttpPost.class);
        verify(httpClient).execute(request.capture());
        assertEquals("report-1", EntityUtils.toString(request.getValue().getEntity()));
    }

    private HttpPostSender postSender(String message) {
        HttpPostSender sender = context.getBean(HttpPostSender.class);
        sender.setURI("https://example.org/report");
        sender.setMessage(message);
        return sender;
    }
}
