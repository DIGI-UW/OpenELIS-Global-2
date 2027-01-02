/**
 * Analyzer Service API Client
 *
 * Provides the lab-facing analyzer instance and Analyzer Type operations.
 * Follows OpenELIS pattern using getFromOpenElisServer, postToOpenElisServerJsonResponse, and fetch for PUT/DELETE
 *
 * Pattern Reference: AGENTS.md Section 5 (Frontend Data Fetching Pattern)
 */

import {
  getFromOpenElisServer,
  postToOpenElisServerJsonResponse,
} from "../components/utils/Utils";
import type {
  Analyzer,
  AnalyzerApiError,
  AnalyzerApiResponse,
  AnalyzerProtocol,
  AnalyzerProfileRef,
} from "../components/analyzers/types";
import { withQueryParam } from "../components/utils/UrlUtils";
import config from "../config.json";

type ExtraParams = unknown;
type JsonObject = Record<string, unknown>;
type ApiCallback<T = AnalyzerApiResponse> = (
  response: T | undefined,
  extraParams?: ExtraParams,
) => void;
type DataCallback<T> = (data: T) => void;

export interface AnalyzerFilters {
  status?: string;
  search?: string;
  includeRetired?: boolean;
  testUnit?: string;
  analyzerType?: string;
  /** "true" for connected analyzers, "false" for instruments that do not send results. */
  sendsResults?: string;
  /** An INSTRUMENT_KIND dictionary id. */
  kind?: string;
  /** IN_SERVICE, RESTRICTED or OUT_OF_SERVICE. */
  serviceStatus?: string;
}

/** An entry of the INSTRUMENT_KIND dictionary category. */
export interface InstrumentKind {
  id: string;
  code: string;
  label: string;
  active: boolean;
}

/** What describes an instrument in the register (OGC-1015). */
export interface InstrumentDetailsPayload {
  name?: string;
  kindId: string;
  makeModel?: string;
  serialNumber?: string;
  assetTag?: string;
  location?: string;
  labUnitIds?: string[];
  usedForTestIds?: string[];
}

export interface InstrumentTestOption {
  id: string;
  value: string;
}

export interface AnalyzersResponse {
  analyzers?: Analyzer[];
}

export interface AnalyzerTypeSummary {
  profileId: string;
  revision: number;
  revisionFingerprint: string;
  displayName: string;
  manufacturer?: string | null;
  model?: string | null;
  source: "SHIPPED" | "SITE" | string;
  status: "ACTIVE" | "INACTIVE" | string;
  protocol: AnalyzerProtocol;
  parentProfileId?: string | null;
  parentRevision?: number | null;
  affectedAnalyzers?: Array<{
    id: string;
    name: string;
    active: boolean;
  }>;
}

export interface AnalyzerTypeCatalog {
  schemaVersion: string;
  catalogFingerprint: string;
  summary: {
    total: number;
    inUse: number;
    needsAttention: number;
    deactivated: number;
  };
  types: AnalyzerTypeSummary[];
  /** Profile files the Bridge set aside, with why; always present, maybe empty. */
  issues: AnalyzerCatalogIssue[];
}

export interface AnalyzerCatalogIssue {
  source: string;
  reason: string;
}

export interface AnalyzerLabUnit {
  id: string;
  name: string;
}

export interface AnalyzerInstancePayload extends JsonObject {
  bridgeId?: string;
  name?: string;
  profileId?: string;
  profileRevision?: number;
  testUnitIds?: string[];
  connectionValues?: Record<string, unknown>;
}

export interface AnalyzerMappingSelection extends JsonObject {
  mappingId: string;
  revision: number;
  mappingFingerprint: string;
}

export interface AnalyzerConnectionProbeCheck {
  key: string;
  status: "PASSED" | "FAILED" | "SKIPPED" | string;
  messageKey: string;
  durationMillis: number;
  details: Record<string, unknown>;
}

export interface AnalyzerConnectionProbeView extends Omit<
  AnalyzerApiError,
  "status"
> {
  schemaVersion: "1.0";
  requestId: string;
  connectionId: string;
  profileRef: AnalyzerProfileRef;
  configRevision: number;
  configFingerprint: string;
  nonMutating: true;
  status: "SUCCEEDED" | "FAILED" | "TIMEOUT" | "BLOCKED" | string;
  startedAt: string;
  completedAt: string;
  checks: AnalyzerConnectionProbeCheck[];
}

export interface AnalyzerActivationResultView extends Omit<
  AnalyzerApiError,
  "status"
> {
  analyzerId: string;
  status: string;
  ready: boolean;
  activated: boolean;
  blockers: Array<{
    code: string;
    args?: Record<string, unknown>;
  }>;
}

export interface AnalyzerDeactivationResultView extends Omit<
  AnalyzerApiError,
  "status"
> {
  analyzerId: string;
  status: string;
  deactivated: boolean;
  failure?: string | null;
}

export type AnalyzerMappingState = "BOUND" | "EXCLUDED" | "UNRESOLVED";

export type AnalyzerUnresolvedReason =
  | "NO_MATCH"
  | "AMBIGUOUS"
  | "INCOMPATIBLE";

/** A code in a code system: a canonical URI or a catalog's own identifier. */
export interface Coding {
  system: string;
  code: string;
  display?: string | null;
}

export interface AnalyzerMappingTestOption {
  id: string;
  name: string;
  code?: string | null;
  /** Every code the test carries, in any system. */
  codings: Coding[];
}

export interface AnalyzerMappingResultOption {
  id: string;
  value: string;
  label: string;
  /** Every code the answer carries, in any system. */
  codings?: Coding[];
  componentId?: string | null;
}

export interface AnalyzerMappingComponentOption {
  id: string;
  code?: string | null;
  label?: string | null;
  primary?: boolean;
  resultType?: string | null;
  unit?: string | null;
}

export type AnalyzerMappingOrigin = "DEFAULT" | "OVERRIDE";

export interface AnalyzerTypeMappingResultRow {
  rawValue: string;
  mappingState: AnalyzerMappingState;
  origin?: AnalyzerMappingOrigin;
  resultOptionId?: string | null;
  selectedOption?: AnalyzerMappingResultOption | null;
  suggestedOption?: AnalyzerMappingResultOption | null;
  unresolvedReason?: AnalyzerUnresolvedReason | null;
}

export interface AnalyzerTypeMappingTestRow {
  sourceRowKey: string;
  rawCode: string;
  aliases: string[];
  testNameHint?: string | null;
  loinc?: string | null;
  unit?: string | null;
  resultType?: string | null;
  /** The codes the profile names the test by, its LOINC code first. */
  codings?: Coding[];
  mappingState: AnalyzerMappingState;
  origin?: AnalyzerMappingOrigin;
  testId?: string | null;
  componentId?: string | null;
  /** Empty for a test's main record. */
  subIdentity?: string;
  callComponentId?: string | null;
  /** The component code the profile declares for this record. */
  componentCode?: string | null;
  /** The component code the profile declares for the main record's call. */
  callComponentCode?: string | null;
  receivedValues?: Array<{
    rawValue: string | null;
    kind: "NUMBER" | "TEXT" | "NO_VALUE";
    value: string | null;
    unit: string | null;
  }>;
  selectedTest?: AnalyzerMappingTestOption | null;
  suggestedTest?: AnalyzerMappingTestOption | null;
  unresolvedReason?: AnalyzerUnresolvedReason | null;
  results: AnalyzerTypeMappingResultRow[];
}

export interface AnalyzerTypeMappingView {
  /** Null for the read-only defaults a new analyzer on the profile would get. */
  analyzerId?: string | null;
  profileId: string;
  profileRevision: number;
  profileFingerprint: string;
  displayName: string;
  protocol: AnalyzerProtocol;
  mappingId?: string | null;
  mappingRevision: number;
  mappingFingerprint?: string | null;
  tests: AnalyzerTypeMappingTestRow[];
  controlRecognition: {
    recognitionFingerprint: string;
    mode: "RULES" | "NONE" | string;
    description: string;
    affirmedNoControlResults: boolean;
    conditions: Array<{
      key: string;
      kind: string;
      sourceLabel: string;
      value?: string | null;
      description: string;
      controlLevel?: string | null;
      controlType?: string | null;
    }>;
  };
  confirmation: {
    state: "UNCONFIRMED" | "CURRENT" | "STALE" | string;
    profileId?: string | null;
    profileRevision: number;
    mappingFingerprint?: string | null;
    recognitionFingerprint?: string | null;
    confirmedBy?: string | null;
    confirmedByDisplayName?: string | null;
    confirmedAt?: string | null;
    confirmedRows: AnalyzerMappingSourceRow[];
    excludedRows: AnalyzerMappingSourceRow[];
  };
}

export interface AnalyzerMappingSourceRow {
  sourceRowKey: string;
  subIdentity?: string;
  rawValue?: string | null;
}

export interface AnalyzerTypeMappingUpdate {
  baseMappingFingerprint?: string | null;
  tests: Array<{
    sourceRowKey: string;
    subIdentity: string;
    mappingState: AnalyzerMappingState;
    testId?: string | null;
    componentId?: string | null;
    callComponentId?: string | null;
  }>;
  results: Array<{
    sourceRowKey: string;
    subIdentity: string;
    rawValue: string;
    mappingState: AnalyzerMappingState;
    testResultId?: string | null;
  }>;
}

export interface AnalyzerTypeMappingConfirmationRequest {
  baseMappingFingerprint: string;
  confirmedRows: AnalyzerMappingSourceRow[];
  excludedRows: AnalyzerMappingSourceRow[];
}

export interface AnalyzerProfileDraftResponse extends AnalyzerApiError {
  draftId?: string;
  kind?: "CREATE" | "DUPLICATE" | "UPDATE" | string;
  baseProfileId?: string | null;
  baseRevision?: number | null;
  profile?: JsonObject & {
    profileMeta?: {
      id?: string;
      displayName?: string;
    };
    catalog?: {
      revision?: number;
      source?: string;
      status?: string;
    };
  };
  validationIssues?: string[];
}

/** A Bridge draft without its profile body. */
export interface AnalyzerTypeDraftSummary {
  draftId: string;
  displayName: string;
  kind: "CREATE" | "DUPLICATE" | "UPDATE" | string;
  updatedBy: string;
  updatedAt: string;
}

export interface AnalyzerTypeDraftDiscardView {
  discarded: boolean;
  error?: string;
  statusCode?: number;
}

export interface AnalyzerControlRecognitionCondition {
  key?: string | null;
  kind: string;
  sourceKey?: string | null;
  sourceLabel?: string | null;
  description?: string | null;
  value?: string | null;
  editable?: boolean;
  controlLevel?: string | null;
  controlType?: string | null;
}

export interface AnalyzerControlRecognitionDraft extends AnalyzerApiError {
  draftId?: string;
  kind?: "CREATE" | "DUPLICATE" | "UPDATE" | string;
  baseProfileId?: string | null;
  baseRevision?: number | null;
  displayName?: string;
  updatedBy?: string;
  updatedAt?: string;
  validationIssues?: string[];
  recognition?: {
    mode?: "RULES" | "NONE" | string | null;
    affirmedNoControlResults: boolean;
    description?: string;
    conditions: AnalyzerControlRecognitionCondition[];
    availableSources: Array<{ key: string; label: string }>;
  };
}

export interface AnalyzerControlRecognitionUpdate {
  mode: "RULES" | "NONE" | string;
  affirmedNoControlResults: boolean;
  conditions: Array<{
    key?: string | null;
    kind: string;
    sourceKey?: string | null;
    value?: string | null;
    controlLevel?: string | null;
    controlType?: string | null;
  }>;
}

/**
 * Get all analyzers with optional filters
 * @param {Object} filters - Optional filters { status, search }
 * @param {Function} callback - Callback function (data) => void
 * @param {AbortSignal|null} signal - Optional AbortSignal to cancel on unmount
 */
export interface AnalyzerDeliveryIssuesResponse {
  status: string;
  data?: {
    count: number;
    rows: Array<{ id: string; state: string; actionable: boolean }>;
    /** False when OpenELIS has no Analyzer Bridge address. */
    bridgeConfigured?: boolean;
    /** False when the Bridge is not paired yet; it may still hold results. */
    bridgePaired?: boolean;
  };
}

/** Results the Analyzer Bridge received but has not delivered to OpenELIS. */
export const getAnalyzerDeliveryIssues = (
  callback: DataCallback<AnalyzerDeliveryIssuesResponse | undefined>,
  signal: AbortSignal | null = null,
) => {
  getFromOpenElisServer("/rest/analyzer/delivery-issues", callback, signal);
};

/** Requeue one retained Bridge receipt without changing its identity. */
export const retryAnalyzerDelivery = (
  id: string,
  callback: DataCallback<
    { status: string; id: string; state: string } | undefined
  >,
) =>
  postToOpenElisServerJsonResponse(
    `/rest/analyzer/delivery-issues/${encodeURIComponent(id)}/retry`,
    "{}",
    callback,
  );

export interface BridgePairingStatus {
  bridgeUrl: string;
  paired: boolean;
  bridgeCertificateSha256?: string | null;
  clientCertificateSha256?: string | null;
  pairedAt?: string | null;
  pairsAutomatically: boolean;
  bundledCertificate: boolean;
  pinCheck?:
    | "MATCHES"
    | "OTHER_CERTIFICATE"
    | "BRIDGE_UNPAIRED"
    | "UNREACHABLE"
    | null;
  clientKeyReadable?: boolean;
}

export type BridgePairingResponse = BridgePairingStatus & {
  errorKey?: string;
  status?: number;
};

export interface RemoteBridge {
  id: string;
  name: string;
  url: string;
  fingerprint: string;
}

const remotesUrl = "/rest/analyzer/bridge-pairing/remotes";

export const getRemoteBridges = (
  callback: DataCallback<RemoteBridge[] | undefined>,
  signal: AbortSignal,
) => getFromOpenElisServer(remotesUrl, callback, signal);

export const getRemoteBridgeStatus = (
  id: string,
  callback: DataCallback<BridgePairingStatus | undefined>,
  signal: AbortSignal,
) =>
  getFromOpenElisServer(
    remotesUrl + "/" + encodeURIComponent(id),
    callback,
    signal,
  );

type RemoteResponse = RemoteBridge & { errorKey?: string };
export const pairRemoteBridge = (
  request: Omit<RemoteBridge, "id"> & { id?: string; code: string },
  callback: (response: RemoteResponse | undefined) => void,
) =>
  postToOpenElisServerJsonResponse<RemoteResponse>(
    remotesUrl,
    JSON.stringify(request),
    callback,
  );

export const getBridgePairing = (
  callback: DataCallback<BridgePairingStatus | undefined>,
  signal: AbortSignal | null = null,
) => {
  getFromOpenElisServer("/rest/analyzer/bridge-pairing", callback, signal);
};

export const pairBridge = (
  code: string,
  fingerprint: string,
  callback: (response: BridgePairingResponse | undefined) => void,
) => {
  postToOpenElisServerJsonResponse<BridgePairingResponse>(
    "/rest/analyzer/bridge-pairing",
    JSON.stringify({ code, fingerprint }),
    callback,
  );
};

export const getAnalyzers = (
  filters: AnalyzerFilters = {},
  callback: DataCallback<AnalyzersResponse | undefined>,
  signal: AbortSignal | null = null,
) => {
  let endpoint = "/rest/analyzer/analyzers";
  const params = new URLSearchParams();

  if (filters) {
    if (filters.status) {
      params.append("status", filters.status);
    }
    if (filters.search) {
      params.append("search", filters.search);
    }
    if (filters.includeRetired) {
      params.append("includeRetired", "true");
    }
    if (filters.testUnit) {
      params.append("labUnit", filters.testUnit);
    }
    if (filters.sendsResults) {
      params.append("sendsResults", filters.sendsResults);
    }
    if (filters.kind) {
      params.append("kind", filters.kind);
    }
    if (filters.serviceStatus) {
      params.append("serviceStatus", filters.serviceStatus);
    }
  }

  if (params.toString()) {
    endpoint += "?" + params.toString();
  }

  getFromOpenElisServer(endpoint, callback, signal);
};

/**
 * Get analyzer by ID
 * @param {String} id - Analyzer ID
 * @param {Function} callback - Callback function (data) => void
 */
export const getAnalyzer = (
  id: string,
  callback: DataCallback<Analyzer | undefined>,
  signal: AbortSignal | null = null,
) => {
  const endpoint = `/rest/analyzer/analyzers/${id}`;
  getFromOpenElisServer(endpoint, callback, signal);
};

export const getAnalyzerLabUnits = (
  callback: DataCallback<AnalyzerLabUnit[]>,
  signal: AbortSignal | null = null,
) => {
  getFromOpenElisServer<AnalyzerLabUnit[]>(
    "/rest/test-catalog/lab-units",
    (response) => callback(response ?? []),
    signal,
  );
};

/**
 * Create new analyzer
 * @param {Object} analyzerData - Profile pin, lab units, and role-applicable instance settings
 * @param {Function} callback - Callback function (response, extraParams) => void
 * @param {*} extraParams - Optional extra parameters passed to callback
 */
export const createAnalyzer = (
  analyzerData: AnalyzerInstancePayload,
  callback: ApiCallback,
  extraParams?: ExtraParams,
) => {
  const endpoint = "/rest/analyzer/analyzers";
  const payload = JSON.stringify(analyzerData);
  postToOpenElisServerJsonResponse(endpoint, payload, callback, extraParams);
};

/**
 * Update analyzer
 * @param {String} id - Analyzer ID
 * @param {Object} analyzerData - Analyzer data to update
 * @param {Function} callback - Callback function (response, extraParams) => void
 * @param {*} extraParams - Optional extra parameters passed to callback
 */
const putAnalyzerJson = (
  endpoint: string,
  data: JsonObject,
  callback: ApiCallback,
  extraParams?: ExtraParams,
) => {
  fetch(config.serverBaseUrl + endpoint, {
    credentials: "include",
    method: "PUT",
    headers: {
      "Content-Type": "application/json",
      "X-CSRF-Token": localStorage.getItem("CSRF") || "",
    },
    body: JSON.stringify(data),
  })
    .then(async (response) => {
      if (!response.ok) {
        // For error responses, try to parse JSON error message
        const errorJson = await response.json().catch(() => ({
          error: `HTTP ${response.status}: ${response.statusText}`,
        }));
        callback(
          {
            ...errorJson,
            status: response.status,
            statusCode: response.status,
            statusText: response.statusText,
          },
          extraParams,
        );
        return;
      }
      // For successful responses, parse JSON normally
      const json = await response.json();
      callback(json, extraParams);
    })
    .catch((error: Error) => {
      callback(
        {
          error: error.message || "Network error",
          message: error.message || "Network error",
          status: 0,
        },
        extraParams,
      );
    });
};

/** The kinds an instrument can be, active or not, in sort order. */
export const getInstrumentKinds = (
  callback: DataCallback<InstrumentKind[]>,
  signal: AbortSignal | null = null,
) => {
  getFromOpenElisServer<InstrumentKind[]>(
    "/rest/analyzer/instruments/kinds",
    (response) => callback(Array.isArray(response) ? response : []),
    signal,
  );
};

/**
 * How many runs still being worked (Open or Held) came from the instrument,
 * stated when it is retired (OGC-1015 FR-A5). Zero when it cannot be read.
 */
export const getInstrumentOpenRuns = (
  id: string,
  callback: (count: number) => void,
  signal: AbortSignal | null = null,
) => {
  getFromOpenElisServer<{ openRuns?: number }>(
    `/rest/analyzer/instruments/${encodeURIComponent(id)}/open-runs`,
    (response) => callback(Number(response?.openRuns) || 0),
    signal,
  );
};

/** The active tests of the catalogue, for an instrument's Used for field. */
export const getInstrumentTestOptions = (
  callback: DataCallback<InstrumentTestOption[]>,
  signal: AbortSignal | null = null,
) => {
  getFromOpenElisServer<InstrumentTestOption[]>(
    "/rest/displayList/ALL_TESTS",
    (response) => callback(Array.isArray(response) ? response : []),
    signal,
  );
};

/** Registers an instrument that does not send results. */
export const createInstrument = (
  payload: InstrumentDetailsPayload,
  callback: ApiCallback,
) => {
  postToOpenElisServerJsonResponse(
    "/rest/analyzer/instruments",
    JSON.stringify(payload),
    callback,
  );
};

/** Changes an instrument's description. */
export const updateInstrumentDetails = (
  id: string,
  payload: InstrumentDetailsPayload,
  callback: ApiCallback,
) => {
  putAnalyzerJson(
    `/rest/analyzer/instruments/${encodeURIComponent(id)}`,
    payload as unknown as JsonObject,
    callback,
  );
};

export const updateAnalyzer = (
  id: string,
  analyzerData: AnalyzerInstancePayload,
  callback: ApiCallback,
  extraParams?: ExtraParams,
) =>
  putAnalyzerJson(
    `/rest/analyzer/analyzers/${id}`,
    analyzerData,
    callback,
    extraParams,
  );

/** Puts the analyzer's reviewed mapping revision in force. */
export const applyAnalyzerMapping = (
  id: string,
  selection: AnalyzerMappingSelection,
  callback: ApiCallback,
  extraParams?: ExtraParams,
) =>
  putAnalyzerJson(
    `/rest/analyzer/analyzers/${id}/mapping/apply`,
    selection,
    callback,
    extraParams,
  );

/**
 * Test TCP connection to analyzer
 * @param {String} id - Analyzer ID
 * @param {Function} callback - Callback function (response, extraParams) => void
 * @param {*} extraParams - Optional extra parameters passed to callback
 */
export const testConnection = (
  id: string,
  callback: ApiCallback<AnalyzerConnectionProbeView>,
  extraParams?: ExtraParams,
) => {
  const endpoint = `/rest/analyzer/analyzers/${id}/test-connection`;
  // POST with empty body
  postToOpenElisServerJsonResponse(
    endpoint,
    JSON.stringify({}),
    callback,
    extraParams,
  );
};

export const getAnalyzerActivationReadiness = (
  id: string,
  callback: DataCallback<AnalyzerActivationResultView | undefined>,
  signal: AbortSignal | null = null,
) => {
  getFromOpenElisServer(
    `/rest/analyzer/analyzers/${id}/activation-readiness`,
    callback,
    signal,
  );
};

export const activateAnalyzer = (
  id: string,
  callback: ApiCallback<AnalyzerActivationResultView>,
) => {
  postAnalyzerLifecycle<AnalyzerActivationResultView>(
    id,
    "activate",
    callback,
    (error) => ({
      analyzerId: id,
      status: "UNKNOWN",
      ready: false,
      activated: false,
      blockers: [],
      error,
      statusCode: 0,
    }),
  );
};

export const startAnalyzerSetupReception = (
  id: string,
  callback: ApiCallback,
) => {
  postAnalyzerLifecycle(id, "setup-reception", callback, (error) => ({
    analyzerId: id,
    receiving: false,
    blockers: [],
    error,
    statusCode: 0,
  }));
};

export const reactivateAnalyzer = (
  id: string,
  callback: ApiCallback<AnalyzerActivationResultView>,
) => {
  postAnalyzerLifecycle<AnalyzerActivationResultView>(
    id,
    "reactivate",
    callback,
    (error) => ({
      analyzerId: id,
      status: "UNKNOWN",
      ready: false,
      activated: false,
      blockers: [],
      error,
      statusCode: 0,
    }),
  );
};

export const deactivateAnalyzer = (
  id: string,
  callback: ApiCallback<AnalyzerDeactivationResultView>,
) => {
  postAnalyzerLifecycle<AnalyzerDeactivationResultView>(
    id,
    "deactivate",
    callback,
    (error) => ({
      analyzerId: id,
      status: "UNKNOWN",
      deactivated: false,
      failure: error,
      error,
      statusCode: 0,
    }),
  );
};

/**
 * Returns an analyzer whose type the Bridge no longer has to the state the
 * upgrade migration leaves one in, so it can be set up again on an available type.
 */
export const resetAnalyzerProfile = (
  id: string,
  callback: (result: { ok: boolean; messageKey?: string }) => void,
) => {
  fetch(config.serverBaseUrl + `/rest/analyzer/analyzers/${id}/reset-profile`, {
    credentials: "include",
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-CSRF-Token": localStorage.getItem("CSRF") || "",
    },
    body: JSON.stringify({}),
  })
    .then(async (response) => {
      const json = await response.json().catch(() => ({}));
      callback({ ok: response.ok, messageKey: json?.messageKey });
    })
    .catch(() => callback({ ok: false }));
};

export interface AnalyzerUseChangeView {
  changed: boolean;
  error?: string;
  messageKey?: string;
  statusCode?: number;
}

/** Retires, restores or deletes an analyzer. */
export const changeAnalyzerUse = (
  id: string,
  action: "retire" | "restore" | "delete",
  callback: ApiCallback<AnalyzerUseChangeView>,
) => {
  const path =
    action === "delete"
      ? `/rest/analyzer/analyzers/${id}`
      : `/rest/analyzer/analyzers/${id}/${action}`;
  fetch(config.serverBaseUrl + path, {
    credentials: "include",
    method: action === "delete" ? "DELETE" : "POST",
    headers: {
      "Content-Type": "application/json",
      "X-CSRF-Token": localStorage.getItem("CSRF") || "",
    },
  })
    .then(async (response) => {
      const json = response.ok ? {} : await response.json().catch(() => ({}));
      callback({
        ...json,
        changed: response.ok,
        ...(!response.ok ? { statusCode: response.status } : {}),
      });
    })
    .catch((error: Error) => {
      callback({ changed: false, error: error.message || "Network error" });
    });
};

const postAnalyzerLifecycle = <T extends object>(
  id: string,
  action: "activate" | "deactivate" | "reactivate" | "setup-reception",
  callback: ApiCallback<T>,
  networkFailure: (error: string) => T,
) => {
  fetch(config.serverBaseUrl + `/rest/analyzer/analyzers/${id}/${action}`, {
    credentials: "include",
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-CSRF-Token": localStorage.getItem("CSRF") || "",
    },
    body: JSON.stringify({}),
  })
    .then(async (response) => {
      const json = await response.json().catch(() => ({}));
      callback({
        ...json,
        ...(!response.ok
          ? {
              statusCode: response.status,
              statusText: response.statusText,
            }
          : {}),
      } as T);
    })
    .catch((error: Error) => {
      callback(networkFailure(error.message || "Network error"));
    });
};

/**
 * Create a new OpenELIS field
 * @param {Object} fieldData - Field data { fieldName, entityType, loincCode, description, fieldType, acceptedUnits }
 * @param {Function} callback - Callback function (response, extraParams) => void
 * @param {*} extraParams - Optional extra parameters passed to callback
 */
export const createField = (
  fieldData: JsonObject,
  callback: ApiCallback,
  extraParams?: ExtraParams,
) => {
  const endpoint = "/rest/analyzer/openelis-fields";
  const payload = JSON.stringify(fieldData);
  postToOpenElisServerJsonResponse(endpoint, payload, callback, extraParams);
};

export const getAnalyzerTypeCatalog = (
  callback: DataCallback<AnalyzerTypeCatalog | undefined>,
  signal: AbortSignal | null = null,
  bridgeId?: string | null,
) => {
  getFromOpenElisServer(
    withQueryParam("/rest/analyzer-types", "bridgeId", bridgeId),
    callback,
    signal,
  );
};

export const getAnalyzerTypeRevision = (
  profileId: string,
  revision: number,
  callback: DataCallback<AnalyzerTypeSummary | undefined>,
  bridgeId?: string | null,
) => {
  getFromOpenElisServer(
    withQueryParam(
      `/rest/analyzer-types/${encodeURIComponent(profileId)}?revision=${revision}`,
      "bridgeId",
      bridgeId,
    ),
    callback,
  );
};

/** The defaults a new analyzer on this profile revision would get. Read-only. */
export const getAnalyzerTypeDefaults = (
  profileId: string,
  revision: number,
  callback: DataCallback<AnalyzerTypeMappingView | undefined>,
  bridgeId?: string | null,
) => {
  getFromOpenElisServer(
    withQueryParam(
      `/rest/analyzer-types/${encodeURIComponent(profileId)}/mapping?revision=${revision}`,
      "bridgeId",
      bridgeId,
    ),
    callback,
  );
};

export const getAnalyzerMappingTests = (
  callback: DataCallback<AnalyzerMappingTestOption[] | undefined>,
) => {
  getFromOpenElisServer("/rest/analyzer-types/mapping-catalog/tests", callback);
};

export const getAnalyzerMappingResultOptions = (
  testId: string,
  callback: DataCallback<AnalyzerMappingResultOption[] | undefined>,
) => {
  getFromOpenElisServer(
    `/rest/analyzer-types/mapping-catalog/tests/${encodeURIComponent(testId)}/result-options`,
    callback,
  );
};

export const getAnalyzerMappingComponents = (
  testId: string,
  callback: DataCallback<AnalyzerMappingComponentOption[] | undefined>,
) => {
  getFromOpenElisServer(
    `/rest/analyzer-types/mapping-catalog/tests/${encodeURIComponent(testId)}/components`,
    callback,
  );
};

const mutateAnalyzerType = <T>(
  endpoint: string,
  method: "POST" | "PUT",
  body: JsonObject,
  callback: ApiCallback<T & AnalyzerApiError>,
) => {
  fetch(config.serverBaseUrl + endpoint, {
    credentials: "include",
    method,
    headers: {
      "Content-Type": "application/json",
      "X-CSRF-Token": localStorage.getItem("CSRF") || "",
    },
    body: JSON.stringify(body),
  })
    .then(async (response) => {
      const json = await response.json().catch(() => ({}));
      if (!response.ok) {
        callback({
          ...json,
          status: response.status,
          statusCode: response.status,
          statusText: response.statusText,
        });
        return;
      }
      callback(json);
    })
    .catch((error: Error) => {
      callback({
        error: error.message || "Network error",
        message: error.message || "Network error",
        status: 0,
      } as T & AnalyzerApiError);
    });
};

/** One record's decision in an adoption plan. */
export interface AnalyzerAdoptionDecision {
  test: {
    sourceRowKey: string;
    subIdentity: string;
    mappingState: AnalyzerMappingState;
    testId?: string | null;
    componentId?: string | null;
    callComponentId?: string | null;
    origin?: string | null;
  };
  results: Array<{
    sourceRowKey: string;
    subIdentity: string;
    rawValue: string;
    mappingState: AnalyzerMappingState;
    testResultId?: string | null;
  }>;
}

export type AnalyzerAdoptionBucket =
  | "UNCHANGED"
  | "CHANGED"
  | "NEEDS_MAPPING"
  | "BLOCKED"
  | "RETIRED";

/** What adopting a newer profile revision does to each record. */
export interface AnalyzerAdoptionReview {
  analyzerId: string;
  profileId: string;
  fromRevision: number;
  toRevision: number;
  rows: Array<{
    key: { sourceRowKey: string; subIdentity: string };
    bucket: AnalyzerAdoptionBucket;
    current: AnalyzerAdoptionDecision | null;
    newDefault: AnalyzerAdoptionDecision | null;
    proposed: AnalyzerAdoptionDecision | null;
    alsoDefault: boolean;
    blockReason: "INACTIVE_TEST" | "HELD_RESULTS" | null;
  }>;
  /** The mapping adoption saves if the operator changes nothing. */
  proposal: AnalyzerTypeMappingView;
}

export const getAnalyzerAdoption = (
  analyzerId: string,
  revision: number,
  callback: DataCallback<AnalyzerAdoptionReview | undefined>,
) => {
  getFromOpenElisServer(
    `/rest/analyzer/analyzers/${encodeURIComponent(analyzerId)}/adoption?revision=${revision}`,
    callback,
  );
};

/** Saves the reviewed decisions as the analyzer's next revision on the newer profile revision. */
export const adoptAnalyzerRevision = (
  analyzerId: string,
  revision: number,
  update: AnalyzerTypeMappingUpdate,
  callback: ApiCallback<
    {
      mappingId: string;
      mappingRevision: number;
      mappingFingerprint: string;
    } & AnalyzerApiError
  >,
) => {
  mutateAnalyzerType(
    `/rest/analyzer/analyzers/${encodeURIComponent(analyzerId)}/adoption?revision=${revision}`,
    "POST",
    update as unknown as JsonObject,
    callback,
  );
};

export const getAnalyzerMapping = (
  analyzerId: string,
  callback: DataCallback<AnalyzerTypeMappingView | undefined>,
) => {
  getFromOpenElisServer(
    `/rest/analyzer/analyzers/${encodeURIComponent(analyzerId)}/mapping`,
    callback,
  );
};

export const saveAnalyzerMapping = (
  analyzerId: string,
  update: AnalyzerTypeMappingUpdate,
  callback: ApiCallback<AnalyzerTypeMappingView & AnalyzerApiError>,
) => {
  mutateAnalyzerType(
    `/rest/analyzer/analyzers/${encodeURIComponent(analyzerId)}/mapping`,
    "PUT",
    update as unknown as JsonObject,
    callback,
  );
};

export const confirmAnalyzerMapping = (
  analyzerId: string,
  request: AnalyzerTypeMappingConfirmationRequest,
  callback: ApiCallback<
    AnalyzerTypeMappingView["confirmation"] & AnalyzerApiError
  >,
) => {
  mutateAnalyzerType(
    `/rest/analyzer/analyzers/${encodeURIComponent(analyzerId)}/mapping/confirm`,
    "POST",
    request as unknown as JsonObject,
    callback,
  );
};

export const createAnalyzerTypeDraft = (
  displayName: string,
  callback: ApiCallback<AnalyzerProfileDraftResponse>,
  bridgeId?: string | null,
) => {
  postToOpenElisServerJsonResponse(
    withQueryParam("/rest/analyzer-types/drafts", "bridgeId", bridgeId),
    JSON.stringify({ displayName }),
    callback,
  );
};

/** The Bridge's starter profile for a protocol, which a new type of that protocol starts from. */
export const getAnalyzerTypeTemplate = (
  protocol: string,
  callback: DataCallback<Record<string, unknown> | undefined>,
  bridgeId?: string | null,
) => {
  getFromOpenElisServer(
    withQueryParam(
      `/rest/analyzer-types/templates/${encodeURIComponent(protocol)}`,
      "bridgeId",
      bridgeId,
    ),
    callback,
  );
};

export const getAnalyzerTypeDraft = (
  draftId: string,
  callback: DataCallback<AnalyzerProfileDraftResponse | undefined>,
  bridgeId?: string | null,
) => {
  getFromOpenElisServer(
    withQueryParam(
      `/rest/analyzer-types/drafts/${encodeURIComponent(draftId)}`,
      "bridgeId",
      bridgeId,
    ),
    callback,
  );
};

export const listAnalyzerTypeDrafts = (
  search: string,
  callback: DataCallback<AnalyzerTypeDraftSummary[] | undefined>,
  bridgeId?: string | null,
) => {
  getFromOpenElisServer(
    withQueryParam(
      `/rest/analyzer-types/drafts?search=${encodeURIComponent(search)}`,
      "bridgeId",
      bridgeId,
    ),
    callback,
  );
};

/** Discards a draft that was never published, which frees its name. */
export const deleteAnalyzerTypeDraft = (
  draftId: string,
  callback: DataCallback<AnalyzerTypeDraftDiscardView>,
  bridgeId?: string | null,
) => {
  fetch(
    config.serverBaseUrl +
      withQueryParam(
        `/rest/analyzer-types/drafts/${encodeURIComponent(draftId)}`,
        "bridgeId",
        bridgeId,
      ),
    {
      credentials: "include",
      method: "DELETE",
      headers: { "X-CSRF-Token": localStorage.getItem("CSRF") || "" },
    },
  )
    .then(async (response) => {
      if (response.ok) {
        callback({ discarded: true });
        return;
      }
      const json = await response.json().catch(() => ({}));
      callback({
        discarded: false,
        error: json?.error,
        statusCode: response.status,
      });
    })
    .catch((error: Error) => {
      callback({ discarded: false, error: error.message || "Network error" });
    });
};

export const updateAnalyzerTypeDraft = (
  draftId: string,
  profile: JsonObject,
  callback: ApiCallback<AnalyzerProfileDraftResponse>,
  bridgeId?: string | null,
) => {
  mutateAnalyzerType(
    withQueryParam(
      `/rest/analyzer-types/drafts/${encodeURIComponent(draftId)}`,
      "bridgeId",
      bridgeId,
    ),
    "PUT",
    { profile },
    callback,
  );
};

export const getAnalyzerTypeControlRecognition = (
  draftId: string,
  callback: DataCallback<AnalyzerControlRecognitionDraft | undefined>,
  bridgeId?: string | null,
) => {
  getFromOpenElisServer(
    withQueryParam(
      `/rest/analyzer-types/drafts/${encodeURIComponent(draftId)}/control-recognition`,
      "bridgeId",
      bridgeId,
    ),
    callback,
  );
};

export const updateAnalyzerTypeControlRecognition = (
  draftId: string,
  update: AnalyzerControlRecognitionUpdate,
  callback: ApiCallback<AnalyzerControlRecognitionDraft>,
  bridgeId?: string | null,
) => {
  mutateAnalyzerType(
    withQueryParam(
      `/rest/analyzer-types/drafts/${encodeURIComponent(draftId)}/control-recognition`,
      "bridgeId",
      bridgeId,
    ),
    "PUT",
    update as unknown as JsonObject,
    callback,
  );
};

export const duplicateAnalyzerType = (
  profileId: string,
  sourceRevision: number,
  displayName: string,
  callback: ApiCallback<AnalyzerProfileDraftResponse>,
  bridgeId?: string | null,
) => {
  postToOpenElisServerJsonResponse(
    withQueryParam(
      `/rest/analyzer-types/${encodeURIComponent(profileId)}/duplicate`,
      "bridgeId",
      bridgeId,
    ),
    JSON.stringify({ sourceRevision, displayName }),
    callback,
  );
};

export const updateSharedAnalyzerType = (
  profileId: string,
  sourceRevision: number,
  callback: ApiCallback<AnalyzerProfileDraftResponse>,
  bridgeId?: string | null,
) => {
  postToOpenElisServerJsonResponse(
    withQueryParam(
      `/rest/analyzer-types/${encodeURIComponent(profileId)}/update`,
      "bridgeId",
      bridgeId,
    ),
    JSON.stringify({ sourceRevision }),
    callback,
  );
};

export const publishAnalyzerTypeDraft = (
  draftId: string,
  callback: ApiCallback<AnalyzerProfileDraftResponse>,
  bridgeId?: string | null,
) => {
  postToOpenElisServerJsonResponse(
    withQueryParam(
      `/rest/analyzer-types/drafts/${encodeURIComponent(draftId)}/publish`,
      "bridgeId",
      bridgeId,
    ),
    "{}",
    callback,
  );
};
