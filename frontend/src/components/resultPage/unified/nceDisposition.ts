/**
 * OGC-1023 (R4, FR-E3) — NCE result dispositions. Refer-out is deliberately
 * NOT here: it is a separate row action (FR-F1, D3/D16).
 *
 *   CANCEL — voids the analysis via the shipped sample-management endpoint.
 *   REJECT — arms the legacy rejection mechanics (reason + cleared value) on
 *            the row; the tech's e-signature Save applies it (FR-A4 — nothing
 *            bypasses the signature).
 *   RETEST — cancels the analysis and orders the same test again on its
 *            sample item in one server save; the repeat appears as pending.
 */
export type NceDisposition = "NONE" | "CANCEL" | "REJECT" | "RETEST";

export interface DispositionRow {
  analysisId?: string;
  sampleItemId?: string;
}

export interface DispositionRequest {
  url: string;
  body: Record<string, unknown>;
}

/**
 * The REST call a disposition maps to; empty when it rides the row's Save
 * instead. RETEST is one call so the cancel and the re-order are saved
 * together: the order never looks complete in between, which would send the
 * patient's ready notice before the repeat is done, and a refused re-order
 * leaves the test as it was.
 */
export const dispositionRequests = (
  disposition: NceDisposition,
  row: DispositionRow,
): DispositionRequest[] => {
  if (!row.analysisId || !row.sampleItemId) {
    return [];
  }
  const body = {
    analysisId: String(row.analysisId),
    sampleItemId: String(row.sampleItemId),
  };
  switch (disposition) {
    case "CANCEL":
      return [{ url: "/rest/sample-management/cancel-test", body }];
    case "RETEST":
      return [{ url: "/rest/sample-management/retest-test", body }];
    default:
      return [];
  }
};
