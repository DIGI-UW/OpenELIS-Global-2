import type { ServiceReason } from "./ServiceStatusTag";
export type AnalyzerStatus =
  | "RETIRED"
  | "INACTIVE"
  | "SETUP"
  | "VALIDATION"
  | "ACTIVE"
  | "ERROR_PENDING"
  | "OFFLINE";

export type AnalyzerProtocol = "ASTM" | "HL7" | "FILE" | string;

export interface AnalyzerProfileRef {
  profileId: string;
  revision: number;
  fingerprint: string;
}

export interface AnalyzerConnectionField {
  key: string;
  labelKey: string;
  helpTextKey?: string;
  inputKind: "TEXT" | "NUMBER" | "SELECT" | "BOOLEAN" | "SECRET" | "FILE_PATH";
  required: boolean;
  defaultValue: unknown;
  currentValue?: unknown;
  isSet?: boolean;
  maskedValue?: string;
  choices: Array<{ value: string; labelKey: string }>;
  visibleWhen?: {
    fieldKey: string;
    operator: "EQUALS" | "NOT_EQUALS" | "IN" | "NOT_IN";
    value: unknown;
  };
  /** Absolute folders the value must lie under, as the Bridge is configured. */
  allowedRoots?: string[];
  validationErrors: string[];
}

export interface AnalyzerConnection {
  schemaVersion: "1.0";
  connectionId: string;
  clientAnalyzerId: string;
  displayName: string;
  profileRef: AnalyzerProfileRef;
  configRevision: number;
  configFingerprint: string;
  fields: AnalyzerConnectionField[];
  readiness: {
    ready: boolean;
    blockers: Array<{
      key: string;
      messageKey: string;
      fieldKeys?: string[];
    }>;
  };
  latestProbe?: {
    requestId: string;
    configRevision: number;
    status: string;
    completedAt: string;
  } | null;
  desiredRuntimeState: string;
  actualRuntimeState: string;
  /** The saved revision the Bridge is receiving on, when it is receiving. */
  activeRuntimeRef?: { configRevision: number } | null;
  updatedAt: string;
}

export interface Analyzer {
  id?: string;
  name?: string;
  analyzerType?: string;
  type?: string;
  testUnitIds?: Array<string | number>;
  active?: boolean;
  status?: AnalyzerStatus;
  lifecycleStage?: AnalyzerStatus;
  lastModified?: string;
  protocol?: AnalyzerProtocol;
  profileId?: string | null;
  profileRevision?: number | null;
  profileFingerprint?: string | null;
  bridgeId?: string | null;
  bridgeConnectionId?: string | null;
  heldResultCount?: number;
  connected?: boolean;
  connection?: AnalyzerConnection;
  connectionErrorKey?: string;
  /** False for an instrument whose results are entered by hand (OGC-1015). */
  sendsResults?: boolean;
  kindId?: string | null;
  kindCode?: string | null;
  kindLabel?: string | null;
  makeModel?: string | null;
  serialNumber?: string | null;
  assetTag?: string | null;
  location?: string | null;
  usedForTestIds?: string[];
  /** IN_SERVICE, RESTRICTED or OUT_OF_SERVICE; null when retired. */
  serviceStatus?: string | null;
  /** How many reasons keep it out of service, and the first of them. */
  serviceReasonCount?: number;
  serviceReason?: ServiceReason | null;
  /** The earliest due check or due date; null when nothing is due. */
  nextDueDate?: string | null;
  /** OVERDUE, DUE_SOON or NEVER_DONE when the next due needs attention. */
  nextDueState?: string | null;
  nextDueEventType?: string | null;
}

export interface AnalyzerApiError {
  error?: string;
  message?: string;
  status?: number;
  statusCode?: number;
  statusText?: string;
  success?: boolean;
  messageKey?: string;
  errorKey?: string;
  messageArgs?: Record<string, unknown>;
  errorArgs?: Record<string, unknown>;
  fieldErrors?: Array<{
    field?: string;
    defaultMessage?: string;
  }>;
}

export type AnalyzerApiResponse = AnalyzerApiError & Record<string, unknown>;
