export interface IdValue {
  id: string;
  value: string;
}

export interface BatchPanel {
  id?: string;
  name: string;
  /** Comma-separated test ids. */
  testIds: string;
}

/** What SampleType reports to the setup form on every change. */
export interface SampleSelection {
  selectedTests: IdValue[];
  selectedPanels: BatchPanel[];
  sampleId: string;
  sampleName: string;
}

/** A study checkbox: "" until it is first ticked. */
export type StudyFlag = boolean | "";

export interface BatchSampleOrderItems {
  newRequesterName?: string;
  labNo: string;
  receivedDateForDisplay?: string | null;
  receivedTime?: string | null;
  referringSiteId?: string;
  referringSiteName?: string;
  referringSiteDepartmentId?: string;
  referringSiteDepartmentName?: string;
}

/** The batch's common fields, posted by the setup page and with each order. */
export interface BatchOrderForm {
  currentDate?: string;
  currentTime?: string;
  sampleTypeSelect?: string;
  sampleTypeSelectId?: string;
  panels?: BatchPanel[];
  testSectionList?: IdValue[];
  tests: IdValue[];
  _ProjectDataVL: {
    dryTubeTaken: StudyFlag;
    edtaTubeTaken: StudyFlag;
    dbsTaken: StudyFlag;
    viralLoadTest: StudyFlag;
  };
  _ProjectDataEID: {
    dryTubeTaken: StudyFlag;
    dbsTaken: StudyFlag;
    dnaPCR: StudyFlag;
  };
  method: string;
  facilityIDCheck?: boolean;
  facilityID?: string;
  PatientInfoCheck?: boolean;
  sampleXML?: string;
  patientProperties: Record<string, unknown>;
  sampleOrderItems: BatchSampleOrderItems;
}

/** The part of the `/rest/SamplePatientEntry` response these pages read. */
export interface SampleEntryPreform {
  sampleOrderItems: { referringSiteList: IdValue[] };
}
