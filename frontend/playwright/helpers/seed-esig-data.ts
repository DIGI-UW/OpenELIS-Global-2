/**
 * E-Sig E2E test data seeding helpers.
 *
 * Creates sample orders via the OpenELIS REST API using the authenticated
 * browser session — same path as the React UI. No direct database access.
 */
import { Page } from "@playwright/test";
import { createSampleOrder } from "./seed-tat-data";

export interface EsigTestData {
  accessionNumber: string;
}

/**
 * Create a sample order for e-sig testing via the REST API.
 *
 * Returns the generated accession number. The order will have analyses
 * in "Not Tested" status, ready for result entry. `testIds` is a
 * comma-separated list of test ids; it defaults to White Blood Cells
 * Count (test 13) alone.
 */
export async function createEsigSampleOrder(
  page: Page,
  testIds?: string,
): Promise<EsigTestData | null> {
  const accessionNumber = await createSampleOrder(page, {
    labNo: "",
    receivedDate: "",
    receivedTime: "",
    testIds,
  });

  if (!accessionNumber) {
    return null;
  }

  return { accessionNumber };
}
