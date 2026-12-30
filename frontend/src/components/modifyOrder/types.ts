export interface IdValue {
  id: string;
  value: string;
}

/** A test of the order: one ordered already, or one a sample can still take. */
export interface OrderTest {
  /** The table's row id, set on this page. */
  id?: string;
  testId: string;
  testName: string;
  analysisId?: string | null;
  sampleItemId?: string | null;
  /** Named on the first row of each sample only, like `sampleType`. */
  accessionNumber?: string | null;
  sampleType?: string | null;
  sampleTypeId?: string | null;
  collectionDate?: string | null;
  collectionTime?: string | null;
  status?: string | null;
  sortOrder?: string | null;
  canCancel?: boolean;
  canceled?: boolean;
  add?: boolean;
  canRemoveSample?: boolean;
  removeSample?: boolean;
  sampleItemChanged?: boolean;
  hasResults?: boolean;
}

export interface SampleXML {
  collectionDate?: string;
  collectionTime?: string;
  collector?: string;
  quantity?: string;
  uom?: string;
  rejected?: boolean;
  rejectionReason?: string;
  storageLocation?: {
    id?: string;
    type?: string;
    positionCoordinate?: string;
  } | null;
}

/** A sample added on this page. */
export interface NewSample {
  key?: string;
  index: number;
  sampleRejected: boolean;
  rejectionReason: string;
  requestReferralEnabled: boolean;
  referralItems: unknown[];
  sampleTypeId: string;
  sampleXML: SampleXML | null;
  panels: unknown[];
  tests: Array<{ id: string; name?: string }>;
}

/** What SampleType reports for the sample at `sampleObjectIndex`. */
export interface SampleTypeUpdate {
  sampleObjectIndex: number;
  sampleTypeId?: string;
  sampleRejected?: boolean;
  rejectionReason?: string;
  selectedTests?: NewSample["tests"];
  selectedPanels?: unknown[];
  sampleXML?: SampleXML | null;
  requestReferralEnabled?: boolean;
  referralItems?: unknown[];
}

export interface QuestionnaireItem {
  linkId: string;
  definition?: string;
  text?: string;
  type?: string;
  repeats?: boolean;
  answerOption?: Array<Record<string, unknown>>;
}

export interface ProgramQuestionnaire {
  id?: string;
  resourceType?: string;
  item?: QuestionnaireItem[];
}

export interface ProgramQuestionnaireResponse {
  resourceType?: string;
  id?: string;
  questionnaire?: string;
  status?: string;
  item?: Array<{
    linkId: string;
    definition?: string;
    text?: string;
    answer?: Array<Record<string, unknown>>;
  }>;
}

export interface SampleOrderItems {
  labNo?: string;
  programId?: string | null;
  additionalQuestions?: ProgramQuestionnaireResponse | null;
  referringSiteId?: string | null;
  referringSiteName?: string | null;
  providerFirstName?: string | null;
  providerLastName?: string | null;
  priority?: string | null;
  modified?: boolean;
  noPatientOverride?: boolean;
  noPatientReasonCode?: string | null;
  noPatientReason?: string | null;
  priorityList?: unknown[] | null;
  programList?: unknown[] | null;
  referringSiteList?: unknown[] | null;
  providersList?: unknown[] | null;
  paymentOptions?: unknown[] | null;
  testLocationCodeList?: unknown[] | null;
}

export interface PatientMessageChoice {
  testId: string;
  testName?: string;
  sms?: boolean;
  email?: boolean;
  includeResult?: boolean;
}

/** The order as `/rest/SampleEdit` loads and saves it. */
export interface ModifyOrderForm {
  accessionNumber?: string;
  newAccessionNumber?: string;
  noSampleFound?: boolean;
  patientId?: string;
  patientName?: string;
  gender?: string;
  dob?: string;
  nationalId?: string;
  subjectNumber?: string;
  existingTests: OrderTest[];
  possibleTests?: OrderTest[];
  testsAwaitingCollection?: IdValue[];
  patientMessageChoices?: PatientMessageChoice[];
  sampleOrderItems: SampleOrderItems;
  sampleXML?: string;
  initialSampleConditionList?: unknown[] | null;
  testSectionList?: unknown[] | null;
}

/** The parts of the `/rest/order/search` response this page reads. */
export interface OrderSearchResult {
  id?: string;
  labNumber?: string;
  workflowType?: string;
  sampleOrderItems?: {
    noPatientOverride?: boolean;
    environmentalFields?: { workflowType?: string };
  };
}

export type ElementError = (path: string) => string | null | undefined;
