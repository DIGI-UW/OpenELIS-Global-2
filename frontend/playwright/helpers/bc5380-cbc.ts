import type { Page } from "@playwright/test";
import { activeTestId } from "./analyzer-catalog-api";
import { createClinicalOrder } from "./analyzer-clinical-order";

/** The parameters Mindray's C.3.3 message reports a value for, with that value and whether it is in range. */
export const BC5380_CBC: Array<{
  test: string;
  value: string;
  normal: boolean;
}> = [
  { test: "White Blood Cells", value: "9.81", normal: true },
  { test: "Red Blood Cells", value: "4.53", normal: true },
  { test: "Hemoglobin", value: "65", normal: false },
  { test: "Mean Corpuscular Volume", value: "89.5", normal: true },
  { test: "Mean Corpuscular Hemoglobin", value: "14.4", normal: false },
  {
    test: "Mean Corpuscular Hemoglobin Concentration",
    value: "160",
    normal: false,
  },
  { test: "RDW-CV", value: "0.133", normal: true },
  { test: "RDW-SD", value: "50.9", normal: true },
  { test: "Hematocrit", value: "0.405", normal: true },
  { test: "Platelets", value: "212", normal: true },
  { test: "Mean Platelet Volume", value: "6.6", normal: false },
  { test: "Platelet Distribution Width", value: "15.4", normal: true },
  { test: "Plateletcrit", value: "1.40", normal: true },
];

/** A whole blood order for every parameter the message reports, with each test's id by name. */
export async function orderCbc(page: Page) {
  const testIds = new Map<string, string>();
  for (const { test } of BC5380_CBC) {
    testIds.set(test, await activeTestId(page, test, "Whole Blood"));
  }
  const order = await createClinicalOrder(page, {
    testIds: [...testIds.values()],
    specimenName: "Whole Blood",
  });
  return { order, testIds };
}
