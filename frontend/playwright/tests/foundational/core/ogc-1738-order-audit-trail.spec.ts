import { test, expect, type Page } from "../../../helpers/test-base";
import type { Locator } from "@playwright/test";
import { LONG_TIMEOUT, NAV_TIMEOUT } from "../../../helpers/timeouts";
import { pickCalendarDay } from "../../../helpers/carbon-date-picker";
import {
  seedOrderForPatient,
  seedPatient,
} from "../../../helpers/seed-patient-order";

/**
 * OGC-1738: the order audit trail named an order's creation row after the
 * field the last change to the order touched, so once Modify Order changed
 * the received date, the row that created the order read "Received Date"
 * instead of its lab number. The order's request date was listed under its
 * stored type name, "requestDate", rather than the "Request Date" label the
 * order screens use.
 */

async function changeReceivedDate(page: Page, labNo: string) {
  await page.goto(`/ModifyOrder?accessionNumber=${encodeURIComponent(labNo)}`, {
    waitUntil: "domcontentloaded",
  });
  const next = page.getByRole("button", { name: "Next", exact: true });
  await expect(next).toBeVisible({ timeout: NAV_TIMEOUT });
  await next.click();
  await next.click();
  const receivedDate = page.locator("#order_receivedDate");
  await expect(receivedDate).toBeVisible({ timeout: NAV_TIMEOUT });
  const before = await receivedDate.inputValue();
  await receivedDate.click();
  await page.locator(".flatpickr-calendar.open .flatpickr-prev-month").click();
  await pickCalendarDay(page, 15);
  await expect(receivedDate).not.toHaveValue(before);

  const saved = page.waitForResponse(
    (response) =>
      response.url().includes("/rest/SampleEdit") &&
      response.request().method() === "POST",
    { timeout: LONG_TIMEOUT },
  );
  await page.getByRole("button", { name: "Submit", exact: true }).click();
  await saved;
  await expect(page.getByText("Successfully saved")).toBeVisible({
    timeout: NAV_TIMEOUT,
  });
}

async function openAuditTrail(page: Page, labNo: string) {
  await page.goto("/qa/qms/audit-trail?type=order", {
    waitUntil: "domcontentloaded",
  });
  await page.getByRole("textbox", { name: "Lab Number" }).fill(labNo);
  const report = page.waitForResponse(
    (response) => response.url().includes("/rest/AuditTrailReport"),
    { timeout: LONG_TIMEOUT },
  );
  await page.getByRole("button", { name: "View Report" }).click();
  await report;
  return page.getByRole("table", { name: "Patient Results" });
}

const rowOf = (page: Page, table: Locator, item: string, identifier: string) =>
  table
    .getByRole("row")
    .filter({ has: page.getByRole("cell", { name: item, exact: true }) })
    .filter({ has: page.getByRole("cell", { name: identifier, exact: true }) });

test.describe("Order audit trail names (OGC-1738)", () => {
  test("after a received date change the order's creation row still names the order, and the request date reads as on the order screens", async ({
    page,
  }) => {
    test.setTimeout(180_000);
    const patient = await seedPatient(page);
    const labNo = await seedOrderForPatient(page, patient);

    await test.step("change the received date in Modify Order", async () => {
      await changeReceivedDate(page, labNo);
    });

    await test.step("the audit trail shows the change and names the creation row by its lab number", async () => {
      const table = await openAuditTrail(page, labNo);
      await expect(
        rowOf(page, table, "Order", "Received Date"),
      ).not.toHaveCount(0, { timeout: NAV_TIMEOUT });
      await expect(rowOf(page, table, "Order", labNo)).not.toHaveCount(0);
    });

    await test.step("the request date is listed as Request Date, never by its stored name", async () => {
      const table = page.getByRole("table", { name: "Patient Results" });
      await expect(
        rowOf(page, table, "Patient History", "Request Date"),
      ).not.toHaveCount(0);
      await expect(
        table.getByRole("cell", { name: "requestDate", exact: true }),
      ).toHaveCount(0);
    });
  });
});
