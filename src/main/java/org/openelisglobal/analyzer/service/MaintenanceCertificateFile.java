package org.openelisglobal.analyzer.service;

/** The certificate PDF of an event, ready to serve. */
public record MaintenanceCertificateFile(String fileName, String contentType, byte[] content) {
}
