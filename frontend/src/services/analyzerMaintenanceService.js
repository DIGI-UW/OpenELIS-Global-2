import {
  getFromOpenElisServer,
  postToOpenElisServerFormDataJsonResponse,
  postToOpenElisServerJsonResponse,
  putToOpenElisServerJsonResponse,
} from "../components/utils/Utils";
import config from "../config.json";

/**
 * The instruments' maintenance log (OGC-1015 FR-B1 to FR-B8). Every writer
 * answers with the saved event, or with { status, messageKey, error } when the
 * server refuses it.
 */
const BASE = "/rest/analyzer/maintenance";

const eventPath = (id, action = "") =>
  `${BASE}/events/${encodeURIComponent(id)}${action ? `/${action}` : ""}`;

export const getMaintenanceEventTypes = (callback, signal = null) =>
  getFromOpenElisServer(
    `${BASE}/event-types`,
    (response) => callback(Array.isArray(response) ? response : []),
    signal,
  );

export const getMaintenanceInstruments = (callback, signal = null) =>
  getFromOpenElisServer(
    `${BASE}/instruments`,
    (response) => callback(Array.isArray(response) ? response : []),
    signal,
  );

/**
 * The events of the instruments in scope (every instrument when none is
 * picked) with the summary counts; null when the log could not be read.
 */
export const getMaintenanceLog = (
  { analyzerIds = [], showArchived = false },
  callback,
  signal = null,
) => {
  const params = new URLSearchParams();
  analyzerIds.forEach((id) => params.append("analyzerIds", id));
  params.set("showArchived", String(showArchived));
  getFromOpenElisServer(
    `${BASE}/events?${params.toString()}`,
    (response) =>
      callback(response && Array.isArray(response.events) ? response : null),
    signal,
  );
};

export const createMaintenanceEvent = (payload, callback) =>
  postToOpenElisServerJsonResponse(
    `${BASE}/events`,
    JSON.stringify(payload),
    callback,
  );

export const updateMaintenanceEvent = (id, payload, callback) =>
  putToOpenElisServerJsonResponse(
    eventPath(id),
    JSON.stringify(payload),
    callback,
  );

const postAction = (id, action, callback) =>
  postToOpenElisServerJsonResponse(eventPath(id, action), "{}", callback);

/**
 * Verify signs the event as the verifier saw it: `version` is the event's
 * version on their page, and the server refuses it once the event has changed.
 */
export const verifyMaintenanceEvent = (id, version, callback) =>
  postToOpenElisServerJsonResponse(
    eventPath(id, "verify"),
    JSON.stringify({ version: version ?? null }),
    callback,
  );

export const archiveMaintenanceEvent = (id, callback) =>
  postAction(id, "archive", callback);

export const unarchiveMaintenanceEvent = (id, callback) =>
  postAction(id, "unarchive", callback);

export const attachMaintenanceCertificate = (id, file, callback) => {
  const formData = new FormData();
  formData.append("file", file);
  postToOpenElisServerFormDataJsonResponse(
    eventPath(id, "certificate"),
    formData,
    callback,
  );
};

/** Where the certificate PDF is shown, or saved when download is true. */
export const maintenanceCertificateUrl = (id, download = false) =>
  `${config.serverBaseUrl}${eventPath(id, "certificate")}${download ? "?download=true" : ""}`;

/** Active users whose name or login matches, for Performed by. */
export const searchMaintenanceUsers = (search, callback, signal = null) =>
  getFromOpenElisServer(
    `/rest/nce/users${search && search.trim() ? `?search=${encodeURIComponent(search.trim())}` : ""}`,
    (response) => callback(Array.isArray(response) ? response : []),
    signal,
  );

/** True when the server answered with a refusal rather than an event. */
export const isRefusal = (response) =>
  !response ||
  (typeof response.status === "number" && response.status >= 400) ||
  (!response.id && (response.error || response.messageKey));
