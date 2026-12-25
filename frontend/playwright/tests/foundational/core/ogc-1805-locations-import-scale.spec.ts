import { test, expect, Page } from "../../../helpers/test-base";
import { NAV_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1805: a country-size organizations file (CPHL's is about 4,090 rows)
 * previews in one go inside the proxy timeout, and when the proxy stops
 * waiting all the same, the page says the server is still working and shows
 * the run once it is recorded, instead of reporting a file it could not read.
 */

const API = "/api/OpenELIS-Global";
const LOCATIONS = "/MasterListsPage/locations";
const COUNTRY_ROWS = 4090;

/** Adds referring clinics the way the Locations form does; returns their ids. */
async function addClinics(page: Page, names: string[]): Promise<string[]> {
  return page.evaluate(
    async ({ api, names }) => {
      const csrf = localStorage.getItem("CSRF") || "";
      const lists = await (
        await fetch(`${api}/rest/locations/lists`, { credentials: "include" })
      ).json();
      const types: Array<{ id: string; name: string }> =
        lists.facilityTypes || [];
      const type =
        types.find((candidate) => candidate.name === "referring clinic") ||
        types[0];
      const ids: string[] = [];
      for (const name of names) {
        const response = await fetch(`${api}/rest/locations/organizations`, {
          method: "POST",
          credentials: "include",
          headers: {
            "Content-Type": "application/json",
            "X-CSRF-Token": csrf,
          },
          body: JSON.stringify({
            kind: "facility",
            name,
            typeIds: [type.id],
            identifiers: [],
          }),
        });
        ids.push((await response.json()).detail.row.id);
      }
      return ids;
    },
    { api: API, names },
  );
}

/** The ids of the clinics whose name contains the text. */
async function clinicIds(page: Page, text: string): Promise<string[]> {
  return page.evaluate(
    async ({ api, text }) => {
      const found = await (
        await fetch(
          `${api}/rest/locations/organizations?view=organizations&pageSize=50&q=${encodeURIComponent(text)}`,
          { credentials: "include" },
        )
      ).json();
      return (found.items || []).map((row: { id: string }) => row.id);
    },
    { api: API, text },
  );
}

async function deactivate(page: Page, ids: string[]) {
  if (!ids.length) {
    return;
  }
  await page.evaluate(
    async ({ api, ids }) => {
      await fetch(`${api}/rest/locations/organizations/active`, {
        method: "POST",
        credentials: "include",
        headers: {
          "Content-Type": "application/json",
          "X-CSRF-Token": localStorage.getItem("CSRF") || "",
        },
        body: JSON.stringify({ ids, active: false, includeChildren: true }),
      });
    },
    { api: API, ids },
  );
}

function organizationsFile(stamp: string, town: string, rows: number) {
  const lines = ["type,code,name,active"];
  for (let i = 1; i <= rows; i++) {
    lines.push(
      `referring clinic,Q${stamp}-${i},${town} ${stamp} Clinic ${i},Y`,
    );
  }
  return Buffer.from(lines.join("\n") + "\n", "utf8");
}

async function stage(page: Page, name: string, buffer: Buffer) {
  await page.goto(`${LOCATIONS}/import`, { waitUntil: "domcontentloaded" });
  await expect(page.getByTestId("locations-import")).toBeVisible({
    timeout: NAV_TIMEOUT,
  });
  await page
    .locator('input[type="file"]')
    .setInputFiles({ name, mimeType: "text/csv", buffer });
  await expect(page.getByTestId("locations-import-file")).toHaveText(name);
}

test.describe("OGC-1805 locations import of a country-size file", () => {
  test("a 4,090-row organizations file previews in one go", async ({
    page,
  }) => {
    test.setTimeout(180_000);
    const stamp = `${Date.now()}`.slice(-7);
    await stage(
      page,
      "organizations-qa-1805-country.csv",
      organizationsFile(stamp, "Kerema", COUNTRY_ROWS),
    );

    await page.getByTestId("locations-import-preview").click();

    await expect(page.getByTestId("locations-import-count-new")).toContainText(
      `${COUNTRY_ROWS}`,
      { timeout: 120_000 },
    );
    await expect(
      page.getByTestId("locations-import-still-working"),
    ).toHaveCount(0);
    await expect(page.getByText(/The import could not be read/)).toHaveCount(0);
  });

  test("when the proxy stops waiting, the page says the server is still working and shows the run when it lands", async ({
    page,
  }) => {
    test.setTimeout(120_000);
    const stamp = `${Date.now()}`.slice(-7);
    const name = "organizations-qa-1805-timeout.csv";
    await page.route("**/rest/locations/import/preview", async (route) => {
      await route.fetch();
      await route.fulfill({
        status: 504,
        contentType: "text/html",
        body: "<html><body>504 Gateway Time-out</body></html>",
      });
    });
    await stage(page, name, organizationsFile(stamp, "Popondetta", 3));

    await page.getByTestId("locations-import-preview").click();

    await expect(
      page.getByTestId("locations-import-still-working"),
    ).toContainText("The server is still previewing this file.");
    await expect(page.getByText(/The import could not be read/)).toHaveCount(0);
    await expect(page.getByTestId("locations-import-preview")).toBeDisabled();

    await expect(
      page.getByTestId("locations-import-finished-late"),
    ).toContainText("The preview finished: 3 New.", { timeout: 60_000 });
    await expect(
      page.getByTestId("locations-import-still-working"),
    ).toHaveCount(0);
    await expect(
      page.locator('[data-testid^="locations-import-run-"]').first(),
    ).toContainText(name);
    await expect(page.getByTestId("locations-import-preview")).toBeEnabled();
  });

  test("a late run that fails on the server says it ended with errors and is marked failed", async ({
    page,
  }) => {
    test.setTimeout(120_000);
    const name = `organizations-qa-1805-failed-${Date.now()}.csv`;
    await page.route("**/rest/locations/import/preview", async (route) => {
      await route.fetch();
      await route.fulfill({
        status: 504,
        contentType: "text/html",
        body: "<html><body>504 Gateway Time-out</body></html>",
      });
    });
    await stage(page, name, Buffer.from("foo,bar\n1,2\n", "utf8"));

    await page.getByTestId("locations-import-preview").click();
    await expect(
      page.getByTestId("locations-import-still-working"),
    ).toContainText("The server is still previewing this file.");

    await expect(
      page.getByTestId("locations-import-failed-late"),
    ).toContainText("The preview ended with errors: 0 New.", {
      timeout: 60_000,
    });
    await expect(
      page.getByTestId("locations-import-finished-late"),
    ).toHaveCount(0);
    const run = page.locator('[data-testid^="locations-import-run-"]').first();
    await expect(run).toContainText(name);
    await expect(run).toContainText("Failed");
  });

  test("a row answered Add as new is added beside a close name, and the confirmation counts it", async ({
    page,
  }) => {
    const stamp = `${Date.now()}`.slice(-7);
    const twin = `Kaugere ${stamp} Health Centre`;
    await page.goto(`${LOCATIONS}/import`, { waitUntil: "domcontentloaded" });
    await expect(page.getByTestId("locations-import")).toBeVisible({
      timeout: NAV_TIMEOUT,
    });
    const seeded = await addClinics(page, [
      twin,
      twin,
      `Kaugere ${stamp} Health Center`,
    ]);
    try {
      await stage(
        page,
        "organizations-qa-1805-twins.csv",
        Buffer.from(`type,code,name,active\nreferring clinic,,${twin},Y\n`),
      );
      await page.getByTestId("locations-import-preview").click();
      await expect(
        page.getByTestId("locations-import-count-decision"),
      ).toContainText("1");
      await page.locator('label[for="decision-2-new"]').click();
      await page.getByTestId("locations-import-apply").click();

      const dialog = page.locator(".cds--modal.is-visible");
      await expect(dialog).toContainText("1 New");
      await dialog.getByRole("button", { name: "Apply", exact: true }).click();

      await expect(page.getByTestId("locations-import-done")).toContainText(
        "1 New",
        { timeout: 60_000 },
      );
      expect(await clinicIds(page, twin)).toHaveLength(3);
    } finally {
      await deactivate(page, [
        ...new Set([...seeded, ...(await clinicIds(page, `Kaugere ${stamp}`))]),
      ]);
    }
  });
});
