import type { Page, Request } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import {
  enterFieldQcResult,
  fieldQcRows,
  seedFieldQcOrder,
  seedFieldQcTest,
} from "../../../helpers/field-qc-orders";
import { signIfAsked } from "../../../helpers/results-nce-ui";
import {
  LONG_TIMEOUT,
  NAV_TIMEOUT,
  TIMEOUT_SCALE,
  UI_TIMEOUT,
} from "../../../helpers/timeouts";

/**
 * OGC-1200 (S-08 FR-04): a validator who loads a range of lab numbers sees
 * the failed field QC of every lab number on the page, acknowledges it once,
 * and that one acknowledgment covers each of them. Order A carries a failed
 * blank and a failed duplicate, order B a failed duplicate only.
 */

const ACK_URL = "/rest/AccessionValidation/qc-acknowledgment";

async function resultEntered(
  page: Page,
  labNo: string,
  values: { parent: string; blank: string; duplicate: string },
) {
  const rows = await fieldQcRows(page, labNo);
  await page.goto(`/Results?accessionNumber=${encodeURIComponent(labNo)}`, {
    waitUntil: "domcontentloaded",
    timeout: NAV_TIMEOUT,
  });
  await enterFieldQcResult(page, rows.parent.analysisId, values.parent);
  await enterFieldQcResult(page, rows.blank.analysisId, values.blank);
  await enterFieldQcResult(page, rows.duplicate.analysisId, values.duplicate);
}

async function loadRange(page: Page, from: string, to: string) {
  await page.goto("/validation", {
    waitUntil: "domcontentloaded",
    timeout: NAV_TIMEOUT,
  });
  await page
    .getByRole("searchbox", { name: "Lab number" })
    .fill(`${from}..${to}`, { timeout: NAV_TIMEOUT });
  await page.getByTestId("validation-load").click();
}

function queueRow(page: Page, labNo: string) {
  return page
    .getByRole("main")
    .getByRole("row")
    .filter({ hasText: labNo })
    .filter({ has: page.getByRole("button", { name: /Review/ }) });
}

function failedQcTable(page: Page) {
  return page
    .getByRole("table")
    .filter({ has: page.getByRole("columnheader", { name: "QC Sample" }) });
}

test("one acknowledgment covers the failed field QC of every lab number in a range", async ({
  page,
}) => {
  test.setTimeout(420_000 * TIMEOUT_SCALE);
  await page.goto("/", { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT });
  const run = Math.random().toString(36).slice(2, 7);
  const target =
    await test.step("a test with a blank ceiling and an RPD limit", () =>
      seedFieldQcTest(page, run, `PW1200V Free chlorine ${run}`, {
        blank: "0.5",
        duplicate: "10",
      }));

  const orderA =
    await test.step("order A: blank and duplicate fail", async () => {
      const labNo = await seedFieldQcOrder(page, `${run}a`, target.id);
      await resultEntered(page, labNo, {
        parent: "100",
        blank: "0.9",
        duplicate: "130",
      });
      return labNo;
    });
  const orderB =
    await test.step("order B: only the duplicate fails", async () => {
      const labNo = await seedFieldQcOrder(page, `${run}b`, target.id);
      await resultEntered(page, labNo, {
        parent: "100",
        blank: "0.2",
        duplicate: "130",
      });
      return labNo;
    });

  await test.step("a range search lists the failures of both lab numbers", async () => {
    await loadRange(page, orderA, orderB);
    await expect(queueRow(page, orderA)).toBeVisible({ timeout: NAV_TIMEOUT });
    await expect(queueRow(page, orderB)).toBeVisible();
    const table = failedQcTable(page);
    await expect(
      table.getByRole("row", { name: `${orderA} BLANK` }),
    ).toBeVisible({
      timeout: UI_TIMEOUT,
    });
    await expect(
      table.getByRole("row", { name: `${orderA} DUPLICATE` }),
    ).toBeVisible();
    await expect(
      table.getByRole("row", { name: `${orderB} DUPLICATE` }),
    ).toBeVisible();
    await expect(
      table.getByRole("row", { name: `${orderB} BLANK` }),
    ).toHaveCount(0);
  });

  await test.step("A cannot be released until the failures are acknowledged", async () => {
    await queueRow(page, orderA)
      .getByRole("button", { name: /Review/ })
      .click();
    const release = page.getByRole("button", { name: "Validate & release" });
    await expect(release).toBeDisabled({ timeout: UI_TIMEOUT });
    await expect(
      page.getByText("Acknowledge the failed QC below before releasing."),
    ).toBeVisible();

    await page
      .locator("label")
      .filter({ hasText: "I have reviewed the QC failures" })
      .click();
    await page
      .getByRole("textbox", { name: "Justification" })
      .fill("Field QC failures reviewed; client values confirmed by rerun.");
    await expect(release).toBeEnabled();

    const acknowledged = page.waitForRequest(
      (request) =>
        request.url().includes(ACK_URL) && request.method() === "POST",
    );
    await release.click();
    const sent = (await acknowledged).postDataJSON();
    expect(sent.accessionNumbers).toEqual(
      expect.arrayContaining([orderA, orderB]),
    );
    expect(sent.analysisIds).toHaveLength(3);
    await signIfAsked(page);
    await expect(queueRow(page, orderA)).toHaveCount(0, {
      timeout: LONG_TIMEOUT,
    });
  });

  await test.step("B is released with no second acknowledgment", async () => {
    await expect(page.getByText(/QC failures detected/)).toHaveCount(0);
    const acknowledgments: Request[] = [];
    page.on("request", (request) => {
      if (request.url().includes(ACK_URL)) acknowledgments.push(request);
    });
    await queueRow(page, orderB)
      .getByRole("button", { name: /Review/ })
      .click();
    const release = page.getByRole("button", { name: "Validate & release" });
    await expect(release).toBeEnabled({ timeout: UI_TIMEOUT });
    await release.click();
    await signIfAsked(page);
    await expect(queueRow(page, orderB)).toHaveCount(0, {
      timeout: LONG_TIMEOUT,
    });
    expect(acknowledgments).toHaveLength(0);
  });
});
