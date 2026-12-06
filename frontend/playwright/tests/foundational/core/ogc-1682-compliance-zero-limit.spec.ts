import { randomInt } from "node:crypto";
import type { Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import { API_PREFIX } from "../../../helpers/admin-ui";
import { seedNumericTests } from "../../../helpers/analyzer-catalog-api";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1682: on the Compliance tab an admin can save a High Limit of 0 and a
 * Low Limit of 0 (E. coli 0 MPN/100 mL), a refused row says why, and saving
 * again after a partial save sends only the refused row.
 */

const SAMPLE_TYPE = "Synthetic Drinking Water";
const suffix = () => Math.random().toString(36).slice(2, 7);

async function csrf(page: Page) {
  return {
    "X-CSRF-Token": await page.evaluate(
      () => localStorage.getItem("CSRF") || "",
    ),
  };
}

test("a High Limit and a Low Limit of 0 save, and a refused row says why", async ({
  page,
}) => {
  test.setTimeout(180_000);
  await page.goto("/", { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT });
  const run = suffix();
  const [seeded] = await seedNumericTests(
    page,
    run,
    [
      {
        name: `PW1682 E coli ${run}`,
        loinc: `${randomInt(1_000_000, 9_000_000)}-${randomInt(0, 9)}`,
      },
    ],
    { testSection: "Biochemistry", sampleType: SAMPLE_TYPE },
  );
  const headers = await csrf(page);
  const created = await page.request.post(
    `${API_PREFIX}/rest/compliance/standards`,
    {
      headers,
      data: {
        name: `PW1682 standard ${run}`,
        issuingBody: "Playwright Ministry",
        regulationNumber: `PW1682-${run}`,
        version: "1",
        countryRegion: "Test",
        status: "ACTIVE",
        effectiveDate: "2026-01-01",
        sampleTypes: [SAMPLE_TYPE],
      },
    },
  );
  expect(created.ok(), "standard created").toBeTruthy();
  const standard = await created.json();

  try {
    const group = await page.request.post(
      `${API_PREFIX}/rest/compliance/standards/${standard.id}/parameter-groups`,
      {
        headers,
        data: { name: "Microbiological", sortOrder: 1, isMandatory: true },
      },
    );
    expect(group.ok(), "parameter group created").toBeTruthy();

    await page.goto("/MasterListsPage/ComplianceStandardsAdmin", {
      waitUntil: "domcontentloaded",
      timeout: NAV_TIMEOUT,
    });
    await page
      .getByRole("tab", { name: "Compliance Tab (Test Editor)" })
      .click();
    await page.locator("#ctt-test-search").fill(seeded.name);
    await page
      .getByRole("button", { name: seeded.name })
      .first()
      .click({ timeout: UI_TIMEOUT });
    await page
      .getByRole("button", { name: /Add Threshold/ })
      .first()
      .click({ timeout: UI_TIMEOUT });
    await page.locator("#add-th-standard").selectOption(String(standard.id));
    await expect(page.locator("#add-th-group option")).toHaveCount(2, {
      timeout: UI_TIMEOUT,
    });
    await page
      .locator("#add-th-group")
      .selectOption({ label: "Microbiological" });

    const limit = (type: string, field: string) =>
      page.locator(`input[id^="mlt-"][id$="-${type}-${field}"]`);
    const tick = (type: string) =>
      page.locator(`label[for^="mlt-"][for$="-${type}"]`).click();
    await tick("MAXIMUM");
    await limit("MAXIMUM", "upper").fill("0");
    await limit("MAXIMUM", "unit").fill("MPN/100 mL");
    await tick("MINIMUM");
    await limit("MINIMUM", "lower").fill("-1");
    await limit("MINIMUM", "unit").fill("MPN/100 mL");

    const sent: string[] = [];
    page.on("request", (request) => {
      if (
        request.method() === "POST" &&
        request.url().endsWith("/rest/compliance/thresholds")
      ) {
        sent.push(request.postDataJSON().thresholdType);
      }
    });
    await page.getByRole("button", { name: "Save Limits" }).click();
    await expect(
      page.getByText("Minimum value cannot be negative"),
    ).toBeVisible({ timeout: UI_TIMEOUT });
    expect([...sent].sort()).toEqual(["MAXIMUM", "MINIMUM"]);

    sent.length = 0;
    await limit("MINIMUM", "lower").fill("0");
    await page.getByRole("button", { name: "Save Limits" }).click();
    await expect(page.getByRole("button", { name: "Save Limits" })).toHaveCount(
      0,
      { timeout: UI_TIMEOUT },
    );
    expect(sent, "only the refused row is sent again").toEqual(["MINIMUM"]);

    const stored = await (
      await page.request.get(
        `${API_PREFIX}/rest/tests/${seeded.id}/compliance-thresholds`,
      )
    ).json();
    const limits = Object.fromEntries(
      stored.map(
        (threshold: {
          thresholdType: string;
          minValue: number;
          maxValue: number;
        }) => [
          threshold.thresholdType,
          threshold.thresholdType === "MAXIMUM"
            ? threshold.maxValue
            : threshold.minValue,
        ],
      ),
    );
    expect(limits).toEqual({ MAXIMUM: 0, MINIMUM: 0 });
    const rows = page
      .getByRole("row")
      .filter({ hasText: `PW1682 standard ${run}` });
    await expect(rows.filter({ hasText: "≤ 0" })).toHaveCount(1);
    await expect(rows.filter({ hasText: "≥ 0" })).toHaveCount(1);
  } finally {
    await page.request.post(
      `${API_PREFIX}/rest/compliance/standards/${standard.id}/archive`,
      { headers },
    );
  }
});
