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
 * Deleting a parameter group says it was deleted, a group that still has
 * linked tests says they must be removed first, and a group a test was
 * linked to meanwhile gives the server's reason and shows that test. The
 * standards list asks the server for one page at a time and searches and
 * sorts on the server, so every standard stays reachable.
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
  const groupIds: Record<string, string> = {};
  for (const [index, name] of groups.entries()) {
    const group = await page.request.post(
      `${API_PREFIX}/rest/compliance/standards/${standard.id}/parameter-groups`,
      { headers, data: { name, sortOrder: index + 1, isMandatory: true } },
    );
    expect(group.ok(), `parameter group ${name} created`).toBeTruthy();
    groupIds[name] = String((await group.json()).id);
  }
  return { standard, headers, groupIds };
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
    await expect(
      page
        .getByRole("row")
        .filter({ hasText: `PW1682 standard ${run}` })
        .filter({ hasText: "≤ 5" }),
      "the stored row is listed while the form stays open",
    ).toHaveCount(1, { timeout: UI_TIMEOUT });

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

    await rows
      .filter({ hasText: "≥ 0" })
      .getByRole("button", { name: "Unlink" })
      .click();
    const unlink = page.getByRole("dialog", { name: "Unlink Threshold" });
    await expect(unlink).toContainText(
      "Its limit is deleted from the standard's parameter group",
    );
    await unlink.getByRole("button", { name: "Cancel" }).click();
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
  const { standard, headers, groupIds } = await seedStandard(page, run, [
    "Chemical",
    "Spare",
    "Busy",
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

    const chemical = editor
      .getByRole("listitem")
      .filter({ has: page.getByRole("button", { name: /Chemical/ }) });
    await expect(
      chemical.getByRole("button", { name: /Chemical/ }),
    ).toContainText("1 test");
    await expect(
      chemical.getByRole("button", { name: /Chemical/ }),
    ).not.toContainText("1 tests");
    await chemical.getByRole("button", { name: /Delete$/ }).click();
    const blocked = page.getByRole("dialog", {
      name: "Delete Parameter Group",
    });
    await expect(blocked).toContainText(
      "1 test is still linked to this group. Remove it from the group before deleting the group.",
    );
    await expect(
      blocked.getByRole("button", { name: /Delete$/ }),
    ).toBeDisabled();
    await blocked.getByRole("button", { name: "Cancel" }).click();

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

    const busy = editor
      .getByRole("listitem")
      .filter({ has: page.getByRole("button", { name: /Busy/ }) });
    await busy.getByRole("button", { name: /Busy/ }).click();
    await expect(busy.getByRole("button", { name: /Busy/ })).toContainText(
      "0 tests",
    );
    await busy.getByRole("button", { name: /Delete$/ }).click();
    const confirm = page.getByRole("dialog", {
      name: "Delete Parameter Group",
    });
    await expect(confirm).toContainText("Delete the parameter group Busy?");
    const linkedMeanwhile = await page.request.post(
      `${API_PREFIX}/rest/compliance/thresholds`,
      {
        headers,
        data: {
          group: { id: groupIds.Busy },
          test: { id: seeded.id },
          parameterCode: `PW1682-${run}`,
          displayName: seeded.name,
          thresholdType: "MAXIMUM",
          maxValue: 4,
          units: "mg/L",
        },
      },
    );
    expect(linkedMeanwhile.ok(), "threshold linked meanwhile").toBeTruthy();
    await confirm.getByRole("button", { name: /Delete$/ }).click();
    await expect(
      page.locator(".cds--toast-notification").filter({
        hasText:
          "Cannot delete parameter group while thresholds reference it. Remove the thresholds first.",
      }),
    ).toBeVisible({ timeout: UI_TIMEOUT });
    await expect(
      busy.getByRole("button", { name: /Busy/ }),
      "the refused group shows what the server found linked",
    ).toContainText("1 test", { timeout: UI_TIMEOUT });
    await expect(
      busy.getByRole("row").filter({ hasText: seeded.name }),
    ).toContainText("≤ 4");
  } finally {
    await page.request.post(
      `${API_PREFIX}/rest/compliance/standards/${standard.id}/archive`,
      { headers },
    );
  }
});

test("Compliance Standards list: the server pages, searches and sorts the standards", async ({
  page,
}) => {
  test.setTimeout(120_000);
  await page.goto("/", { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT });
  const run = suffix();
  const { standard, headers } = await seedStandard(page, run, ["Spare"]);
  const listRequests: URL[] = [];
  page.on("request", (request) => {
    const url = new URL(request.url());
    if (
      request.method() === "GET" &&
      url.pathname.endsWith("/rest/compliance/standards")
    ) {
      listRequests.push(url);
    }
  });

  try {
    await page.goto("/MasterListsPage/ComplianceStandardsAdmin", {
      waitUntil: "domcontentloaded",
      timeout: NAV_TIMEOUT,
    });
    await expect.poll(() => listRequests.length).toBeGreaterThan(0);
    expect(listRequests[0].searchParams.get("page")).toBe("0");
    expect(listRequests[0].searchParams.get("size")).toBe("25");

    const name = `PW1682 standard ${run}`;
    await page.getByRole("searchbox", { name: "Search standards" }).fill(name);
    await expect(page.getByRole("button", { name, exact: true })).toBeVisible({
      timeout: UI_TIMEOUT,
    });
    await expect
      .poll(() => listRequests.at(-1)?.searchParams.get("q"))
      .toBe(name);
    expect(listRequests.at(-1)?.searchParams.get("page")).toBe("0");

    await page.getByRole("button", { name: "Issuing Body" }).click();
    await expect(
      page.getByRole("columnheader", { name: /Issuing Body/ }),
    ).toHaveAttribute("aria-sort", "ascending");
    await expect
      .poll(() => listRequests.at(-1)?.searchParams.get("sortBy"))
      .toBe("issuingBody");
    await page.getByRole("button", { name: "Issuing Body" }).click();
    await expect
      .poll(() => listRequests.at(-1)?.searchParams.get("sortDir"))
      .toBe("desc");
    await expect(page.getByRole("button", { name, exact: true })).toBeVisible();

    await page
      .getByRole("searchbox", { name: "Search standards" })
      .fill(`${name} nothing`);
    await expect(
      page.getByText("No compliance standard matches the search and filters."),
    ).toBeVisible({ timeout: UI_TIMEOUT });

    const failingSearch = (url: URL) =>
      url.pathname.endsWith("/rest/compliance/standards") &&
      url.searchParams.get("q") === name;
    await page.route(failingSearch, (route) =>
      route.fulfill({
        status: 503,
        contentType: "application/json",
        body: "{}",
      }),
    );
    await page.getByRole("searchbox", { name: "Search standards" }).fill(name);
    const loadError = page.getByRole("cell", {
      name: /Could not load the compliance standards\./,
    });
    await expect(loadError).toBeVisible({ timeout: UI_TIMEOUT });
    await expect(
      page.getByText("No compliance standard matches the search and filters."),
    ).toBeHidden();
    await page.unroute(failingSearch);
    await loadError.getByRole("button", { name: "Retry" }).click();
    await expect(page.getByRole("button", { name, exact: true })).toBeVisible({
      timeout: UI_TIMEOUT,
    });
    await expect(loadError).toBeHidden();
  } finally {
    await page.request.post(
      `${API_PREFIX}/rest/compliance/standards/${standard.id}/archive`,
      { headers },
    );
  }
});
