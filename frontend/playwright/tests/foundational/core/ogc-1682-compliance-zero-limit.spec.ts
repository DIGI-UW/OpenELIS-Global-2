import { randomInt } from "node:crypto";
import type { Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import { API_PREFIX } from "../../../helpers/admin-ui";
import { seedNumericTests } from "../../../helpers/analyzer-catalog-api";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1682: an admin can save a limit of 0 (E. coli 0 MPN/100 mL), a refused
 * row says why, and saving again after a partial save sends only what
 * changed: the refused rows are posted and a stored row that was edited is
 * updated, on the Compliance tab and in a standard's Link Test to Group.
 * Deleting a parameter group says it was deleted.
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

async function seedTest(page: Page, run: string, label: string) {
  const [seeded] = await seedNumericTests(
    page,
    run,
    [
      {
        name: `PW1682 ${label} ${run}`,
        loinc: `${randomInt(1_000_000, 9_000_000)}-${randomInt(0, 9)}`,
      },
    ],
    { testSection: "Biochemistry", sampleType: SAMPLE_TYPE },
  );
  return seeded;
}

async function seedStandard(page: Page, run: string, groups: string[]) {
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
  for (const [index, name] of groups.entries()) {
    const group = await page.request.post(
      `${API_PREFIX}/rest/compliance/standards/${standard.id}/parameter-groups`,
      { headers, data: { name, sortOrder: index + 1, isMandatory: true } },
    );
    expect(group.ok(), `parameter group ${name} created`).toBeTruthy();
  }
  return { standard, headers };
}

function recordThresholdWrites(page: Page) {
  const writes: string[] = [];
  page.on("request", (request) => {
    const url = request.url();
    if (!/\/rest\/compliance\/thresholds(\/\d+)?$/.test(url)) {
      return;
    }
    if (request.method() === "POST" || request.method() === "PUT") {
      writes.push(
        `${request.method()} ${request.postDataJSON().thresholdType}`,
      );
    }
  });
  return writes;
}

async function storedLimits(page: Page, testId: string, standardId: string) {
  const rows = await (
    await page.request.get(
      `${API_PREFIX}/rest/tests/${testId}/compliance-thresholds`,
    )
  ).json();
  return Object.fromEntries(
    rows
      .filter(
        (row: { group?: { standard?: { id: string } } }) =>
          String(row.group?.standard?.id) === String(standardId),
      )
      .map(
        (row: {
          thresholdType: string;
          minValue?: number | null;
          maxValue?: number | null;
        }) => [row.thresholdType, [row.minValue ?? null, row.maxValue ?? null]],
      ),
  );
}

test("Compliance tab: limits of 0 save, a refused row says why, and a retry updates the stored row", async ({
  page,
}) => {
  test.setTimeout(180_000);
  await page.goto("/", { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT });
  const run = suffix();
  const seeded = await seedTest(page, run, "E coli");
  const { standard, headers } = await seedStandard(page, run, [
    "Microbiological",
  ]);

  try {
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
    await limit("MAXIMUM", "upper").fill("5");
    await limit("MAXIMUM", "unit").fill("MPN/100 mL");
    await tick("MINIMUM");
    await limit("MINIMUM", "lower").fill("-1");
    await limit("MINIMUM", "unit").fill("MPN/100 mL");

    const writes = recordThresholdWrites(page);
    await page.getByRole("button", { name: "Save Limits" }).click();
    await expect(
      page.getByText("Minimum value cannot be negative"),
    ).toBeVisible({ timeout: UI_TIMEOUT });
    expect([...writes].sort()).toEqual(["POST MAXIMUM", "POST MINIMUM"]);

    writes.length = 0;
    await limit("MAXIMUM", "upper").fill("0");
    await limit("MINIMUM", "lower").fill("0");
    await page.getByRole("button", { name: "Save Limits" }).click();
    await expect(page.getByRole("button", { name: "Save Limits" })).toHaveCount(
      0,
      { timeout: UI_TIMEOUT },
    );
    expect(
      [...writes].sort(),
      "the refused row is posted and the edited stored row is updated",
    ).toEqual(["POST MINIMUM", "PUT MAXIMUM"]);

    expect(await storedLimits(page, seeded.id, standard.id)).toEqual({
      MAXIMUM: [null, 0],
      MINIMUM: [0, null],
    });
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

test("Link Test to Group: a refused row says why, a retry finishes the link, and a deleted group goes", async ({
  page,
}) => {
  test.setTimeout(180_000);
  await page.goto("/", { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT });
  const run = suffix();
  const seeded = await seedTest(page, run, "Lead");
  const { standard, headers } = await seedStandard(page, run, [
    "Chemical",
    "Spare",
  ]);

  try {
    await page.goto("/MasterListsPage/ComplianceStandardsAdmin", {
      waitUntil: "domcontentloaded",
      timeout: NAV_TIMEOUT,
    });
    await page
      .getByRole("button", { name: `PW1682 standard ${run}`, exact: true })
      .click({ timeout: UI_TIMEOUT });
    const editor = page.locator(".compliance-standard-editor");
    await editor.getByRole("button", { name: /Chemical/ }).click();
    await editor.getByRole("button", { name: "Link Test to Group" }).click();
    await editor.getByLabel("Search test catalog").fill(seeded.name);
    await editor
      .getByRole("button", { name: new RegExp(seeded.name) })
      .first()
      .click();

    const limit = (type: string, field: string) =>
      editor.locator(`input[id^="mlt-"][id$="-${type}-${field}"]`);
    const tick = (type: string) =>
      editor.locator(`label[for^="mlt-"][for$="-${type}"]`).click();
    await tick("MAXIMUM");
    await limit("MAXIMUM", "upper").fill("-0.5");
    await limit("MAXIMUM", "unit").fill("mg/L");
    await tick("RANGE");
    await limit("RANGE", "lower").fill("0");
    await limit("RANGE", "upper").fill("1");
    await limit("RANGE", "unit").fill("mg/L");

    const writes = recordThresholdWrites(page);
    await editor.getByRole("button", { name: "Save Limits" }).click();
    await expect(
      editor.getByText("Maximum value cannot be negative"),
    ).toBeVisible({ timeout: UI_TIMEOUT });
    await expect(editor.getByText("Could not save this row.")).toHaveCount(0);
    expect([...writes].sort()).toEqual(["POST MAXIMUM", "POST RANGE"]);

    writes.length = 0;
    await limit("MAXIMUM", "upper").fill("0");
    await limit("RANGE", "upper").fill("2");
    await editor.getByRole("button", { name: "Save Limits" }).click();
    await expect(
      editor.getByRole("button", { name: "Save Limits" }),
    ).toHaveCount(0, { timeout: UI_TIMEOUT });
    expect([...writes].sort()).toEqual(["POST MAXIMUM", "PUT RANGE"]);
    expect(await storedLimits(page, seeded.id, standard.id)).toEqual({
      MAXIMUM: [null, 0],
      RANGE: [0, 2],
    });
    const linked = editor
      .getByRole("row")
      .filter({ has: page.getByRole("cell", { name: seeded.name }) });
    await expect(linked).toContainText("0–2");
    await expect(linked).toContainText("≤ 0");

    const spare = editor
      .getByRole("listitem")
      .filter({ has: page.getByRole("button", { name: /Spare/ }) });
    await spare.getByRole("button", { name: /Spare/ }).click();
    await spare.getByRole("button", { name: /Delete$/ }).click();
    await page
      .getByRole("dialog", { name: "Delete Parameter Group" })
      .getByRole("button", { name: /Delete$/ })
      .click();
    await expect(
      page
        .locator(".cds--toast-notification")
        .filter({ hasText: "Parameter group deleted." }),
    ).toBeVisible({ timeout: UI_TIMEOUT });
    await expect(editor.getByRole("button", { name: /Spare/ })).toHaveCount(0);
  } finally {
    await page.request.post(
      `${API_PREFIX}/rest/compliance/standards/${standard.id}/archive`,
      { headers },
    );
  }
});
