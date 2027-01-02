import {
  getFromOpenElisServer,
  postToOpenElisServerJsonResponse,
  putToOpenElisServerJsonResponse,
} from "../components/utils/Utils";

const BASE = "/rest/analyzer/service-status";

const statusPath = (analyzerId, rest = "") =>
  `${BASE}/${encodeURIComponent(analyzerId)}${rest}`;

/**
 * An instrument's service status, reasons, required checks and manual removal
 * (OGC-1015 FR-D4), as the server works them out; null when it cannot be read.
 */
export const getServiceStatus = (analyzerId, callback, signal = null) =>
  getFromOpenElisServer(
    statusPath(analyzerId),
    (response) =>
      callback(response && Array.isArray(response.checks) ? response : null),
    signal,
  );

export const addRequiredCheck = (analyzerId, payload, callback) =>
  postToOpenElisServerJsonResponse(
    statusPath(analyzerId, "/checks"),
    JSON.stringify(payload),
    callback,
  );

export const updateRequiredCheck = (analyzerId, checkId, payload, callback) =>
  putToOpenElisServerJsonResponse(
    statusPath(analyzerId, `/checks/${encodeURIComponent(checkId)}`),
    JSON.stringify(payload),
    callback,
  );

export const deactivateRequiredCheck = (analyzerId, checkId, callback) =>
  postToOpenElisServerJsonResponse(
    statusPath(analyzerId, `/checks/${encodeURIComponent(checkId)}/deactivate`),
    "{}",
    callback,
  );

export const takeOutOfService = (analyzerId, note, callback) =>
  postToOpenElisServerJsonResponse(
    statusPath(analyzerId, "/take-out"),
    JSON.stringify({ note }),
    callback,
  );

export const returnToService = (analyzerId, callback) =>
  postToOpenElisServerJsonResponse(
    statusPath(analyzerId, "/return"),
    "{}",
    callback,
  );
