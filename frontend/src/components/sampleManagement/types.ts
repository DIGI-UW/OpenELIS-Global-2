/** A test ordered on a sample item (`TestSummaryDTO`). */
export interface OrderedTest {
  analysisId: string;
  testId?: string;
  testName?: string;
  status?: string;
  /** Epoch milliseconds. */
  orderedDate?: number;
}

/** An aliquot listed under its parent (`AliquotSummaryDTO`). */
export interface AliquotSummary {
  id: string;
  externalId?: string;
  quantity?: number;
  remainingQuantity?: number;
  effectiveRemainingQuantity?: number;
  createdDate?: number;
}

/** A sample item (`SampleItemDTO`). The server leaves out null fields. */
export interface SampleItem {
  id: string;
  externalId?: string;
  sampleAccessionNumber?: string;
  sampleType?: string;
  sampleTypeId?: string;
  quantity?: number;
  remainingQuantity?: number;
  /** `remainingQuantity`, or `quantity` when that is not set. */
  effectiveRemainingQuantity?: number;
  unitOfMeasure?: string;
  unitOfMeasureId?: string;
  status?: string;
  statusId?: string;
  parentId?: string;
  parentExternalId?: string;
  childAliquots: AliquotSummary[];
  orderedTests: OrderedTest[];
  hasRemainingQuantity: boolean;
  isAliquot?: boolean;
  nestingLevel: number;
}

/** Response of `/rest/sample-management/search`. */
export interface SearchSamplesResponse {
  accessionNumber: string;
  sampleItems: SampleItem[];
  totalCount: number;
}

/** Response of `/rest/sample-management/aliquot`. */
export interface CreateAliquotResponse {
  /** The first of `aliquots`. */
  aliquot: SampleItem;
  aliquots: SampleItem[];
  aliquotCount: number;
  parentUpdatedRemainingQuantity?: number;
  quantityPerAliquot?: number;
  message?: string;
}

export interface TestAdditionResult {
  sampleItemId: string;
  sampleItemExternalId?: string;
  success: boolean;
  message?: string;
  addedTestIds?: string[];
  skippedTestIds?: string[];
}

/** Response of `/rest/sample-management/add-tests`. */
export interface AddTestsResponse {
  successCount: number;
  results: TestAdditionResult[];
}

/** Body of a failed `/rest/sample-management` request. */
export interface ErrorResponse {
  error?: string;
  message?: string;
}

/** The message shown above the search, an error unless `kind` says otherwise. */
export interface SearchNotification {
  message: string;
  kind?: "success";
}

export type SearchResultsHandler = (
  response: SearchSamplesResponse | null,
  error: SearchNotification | null,
) => void;
