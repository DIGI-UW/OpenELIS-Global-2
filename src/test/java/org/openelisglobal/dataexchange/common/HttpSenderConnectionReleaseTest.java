package org.openelisglobal.dataexchange.common;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import org.apache.http.HttpEntity;
import org.apache.http.HttpStatus;
import org.apache.http.StatusLine;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.impl.client.CloseableHttpClient;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

public class HttpSenderConnectionReleaseTest {

    @Test
    public void httpGetSender_closesResponseAndConsumesEntityOnSuccess() throws IOException {
        CloseableHttpClient httpClient = mock(CloseableHttpClient.class);
        CloseableHttpResponse response = mock(CloseableHttpResponse.class);
        StatusLine statusLine = mock(StatusLine.class);
        HttpEntity entity = mock(HttpEntity.class);
        InputStream stream = mock(InputStream.class);

        when(statusLine.getStatusCode()).thenReturn(HttpStatus.SC_OK);
        when(response.getStatusLine()).thenReturn(statusLine);
        when(response.getEntity()).thenReturn(entity);
        when(entity.isStreaming()).thenReturn(true);
        when(entity.getContent()).thenReturn(stream);
        when(httpClient.execute(any(HttpGet.class))).thenReturn(response);

        HttpGetSender sender = new HttpGetSender();
        ReflectionTestUtils.setField(sender, "httpClient", httpClient);
        sender.setURI("https://example.org/health");

        assertTrue(sender.sendMessage());
        assertEquals(HttpStatus.SC_OK, sender.getSendResponse());
        verify(stream).close();
        verify(response).close();
    }

    @Test
    public void httpGetSender_closesResponseOnNon200Status() throws IOException {
        CloseableHttpClient httpClient = mock(CloseableHttpClient.class);
        CloseableHttpResponse response = mock(CloseableHttpResponse.class);
        StatusLine statusLine = mock(StatusLine.class);

        when(statusLine.getStatusCode()).thenReturn(HttpStatus.SC_INTERNAL_SERVER_ERROR);
        when(response.getStatusLine()).thenReturn(statusLine);
        when(httpClient.execute(any(HttpGet.class))).thenReturn(response);

        HttpGetSender sender = new HttpGetSender();
        ReflectionTestUtils.setField(sender, "httpClient", httpClient);
        sender.setURI("https://example.org/health");

        assertFalse(sender.sendMessage());
        assertEquals(HttpStatus.SC_INTERNAL_SERVER_ERROR, sender.getSendResponse());
        verify(response).close();
    }

    @Test
    public void httpPostSender_closesResponseAndConsumesEntityOnSuccess() throws IOException {
        CloseableHttpClient httpClient = mock(CloseableHttpClient.class);
        CloseableHttpResponse response = mock(CloseableHttpResponse.class);
        StatusLine statusLine = mock(StatusLine.class);
        HttpEntity entity = mock(HttpEntity.class);
        InputStream stream = mock(InputStream.class);

        when(statusLine.getStatusCode()).thenReturn(HttpStatus.SC_OK);
        when(response.getStatusLine()).thenReturn(statusLine);
        when(response.getEntity()).thenReturn(entity);
        when(entity.isStreaming()).thenReturn(true);
        when(entity.getContent()).thenReturn(stream);
        when(httpClient.execute(any(HttpPost.class))).thenReturn(response);

        HttpPostSender sender = new HttpPostSender();
        ReflectionTestUtils.setField(sender, "httpClient", httpClient);
        sender.setURI("https://example.org/report");
        sender.setMessage("payload");

        assertTrue(sender.sendMessage());
        assertEquals(HttpStatus.SC_OK, sender.getSendResponse());
        verify(stream).close();
        verify(response).close();
    }

    @Test
    public void httpPostSender_closesResponseOnNon200Status() throws IOException {
        CloseableHttpClient httpClient = mock(CloseableHttpClient.class);
        CloseableHttpResponse response = mock(CloseableHttpResponse.class);
        StatusLine statusLine = mock(StatusLine.class);

        when(statusLine.getStatusCode()).thenReturn(HttpStatus.SC_BAD_GATEWAY);
        when(response.getStatusLine()).thenReturn(statusLine);
        when(httpClient.execute(any(HttpPost.class))).thenReturn(response);

        HttpPostSender sender = new HttpPostSender();
        ReflectionTestUtils.setField(sender, "httpClient", httpClient);
        sender.setURI("https://example.org/report");
        sender.setMessage("payload");

        assertFalse(sender.sendMessage());
        assertEquals(HttpStatus.SC_BAD_GATEWAY, sender.getSendResponse());
        verify(response).close();
    }

    @Test
    public void httpPostSender_missingMessageReturnsFalseWithMessageError() {
        HttpPostSender sender = new HttpPostSender();
        sender.setURI("https://example.org/report");
        sender.setMessage(null);

        assertFalse(sender.sendMessage());
        assertEquals(2, sender.getErrors().size());
        assertTrue(sender.getErrors().get(0).contains("message"));
    }
}
