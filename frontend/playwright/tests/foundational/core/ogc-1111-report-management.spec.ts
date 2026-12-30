import type { Page } from "@playwright/test";
import { getDocument } from "pdfjs-dist/legacy/build/pdf.mjs";
import { csrfToken } from "../../../helpers/api-session";
import { createLabUnitUser, signInAs } from "../../../helpers/lab-unit-users";
import { printedReport } from "../../../helpers/patient-report";
import {
  createSampleOrder,
  enterResults,
} from "../../../helpers/seed-tat-data";
import { test, expect } from "../../../helpers/test-base";
import {
  NAV_TIMEOUT,
  TIMEOUT_SCALE,
  UI_TIMEOUT,
} from "../../../helpers/timeouts";

/**
 * OGC-1111: Report Management (Admin > Report Management) holds the print
 * defaults every printed report follows and lists the reports OpenELIS
 * prints. Only the Admin role opens it.
 */

const API = "/api/OpenELIS-Global";
const PAGE = "/MasterListsPage/reportManagement";
const SETTINGS = ["reportPaperSize", "reportPageNumbers"] as const;

type Stored = { id: string; value: string };

async function storedSettings(page: Page): Promise<Record<string, Stored>> {
  const response = await page.request.get(
    `${API}/rest/PrintedReportsConfigurationMenu`,
  );
  expect(response.status()).toBe(200);
  const rows = (await response.json()).menuList as {
    id: string;
    name: string;
    value: string;
  }[];
  return Object.fromEntries(
    rows
      .filter((row) => (SETTINGS as readonly string[]).includes(row.name))
      .map((row) => [row.name, { id: row.id, value: row.value }]),
  );
}

/** Puts a setting back the way the page saves it: the stored form, new value. */
async function restore(page: Page, setting: Stored) {
  const url = `${API}/rest/PrintedReportsConfiguration?ID=${setting.id}`;
  const form = await (await page.request.get(url)).json();
  const response = await page.request.post(url, {
    headers: { "X-CSRF-Token": await csrfToken(page) },
    data: { ...form, value: setting.value },
  });
  expect(response.status()).toBe(200);
}

async function pageSizeOf(pdf: Buffer): Promise<number[]> {
  const document = await getDocument({ data: new Uint8Array(pdf) }).promise;
  try {
    const first = await document.getPage(1);
    return first.view.map((value: number) => Math.round(value));
  } finally {
    await document.destroy();
  }
}

async function chooseAndSave(page: Page, paperLabel: string) {
  const radio = page.getByRole("radio", { name: paperLabel });
  await page.locator(`label[for="${await radio.getAttribute("id")}"]`).click();
  await expect(radio).toBeChecked();
  const saved = page.waitForResponse(
    (response) =>
      response.url().includes("/rest/PrintedReportsConfiguration?ID=") &&
      response.request().method() === "POST",
  );
  await page.getByRole("button", { name: "Save", exact: true }).click();
  await saved;
  await expect(
    page.getByText("Print defaults saved. New reports use them from now on."),
  ).toBeVisible({ timeout: UI_TIMEOUT });
}

test.describe("Report Management", () => {
  test("an administrator sets the paper size and the next patient report prints on it", async ({
    page,
  }) => {
    test.setTimeout(240_000 * TIMEOUT_SCALE);
    const before = await storedSettings(page);
    expect(Object.keys(before).sort()).toEqual([...SETTINGS].sort());
    try {
      const accession = await test.step("an order with a result", async () => {
        const labNo = await createSampleOrder(page, {
          labNo: "",
          receivedDate: "",
          receivedTime: "",
        });
        await enterResults(page, labNo);
        return labNo;
      });

      await test.step("open Report Management from the Admin menu", async () => {
        await page.goto("/MasterListsPage", { waitUntil: "domcontentloaded" });
        await page.locator('[data-cy="reportManagement"]').click();
        await expect(page).toHaveURL(new RegExp(`${PAGE}$`));
        await expect(
          page.getByRole("heading", { name: "Report Management" }),
        ).toBeVisible({ timeout: NAV_TIMEOUT });
        await expect(
          page.getByRole("radio", { name: "A4 (210 × 297 mm)" }),
        ).toBeVisible({ timeout: UI_TIMEOUT });
      });

      await test.step("Letter: stored and printed on 612 x 792 pt", async () => {
        await chooseAndSave(page, "US Letter (8.5 × 11 in)");
        expect((await storedSettings(page)).reportPaperSize.value).toBe(
          "Letter",
        );
        expect(await pageSizeOf(await printedReport(page, accession))).toEqual([
          0, 0, 612, 792,
        ]);
      });

      await test.step("A4: stored and printed on 595 x 842 pt", async () => {
        await page.goto(PAGE, { waitUntil: "domcontentloaded" });
        await expect(
          page.getByRole("radio", { name: "US Letter (8.5 × 11 in)" }),
        ).toBeChecked({ timeout: UI_TIMEOUT });
        await chooseAndSave(page, "A4 (210 × 297 mm)");
        expect((await storedSettings(page)).reportPaperSize.value).toBe("A4");
        expect(await pageSizeOf(await printedReport(page, accession))).toEqual([
          0, 0, 595, 842,
        ]);
      });

      await test.step("page numbers on other reports: switched and stored", async () => {
        await page.goto(PAGE, { waitUntil: "domcontentloaded" });
        const pageNumbers = page.getByRole("switch", {
          name: /Page numbers on other reports/,
        });
        await expect(pageNumbers).toBeVisible({ timeout: UI_TIMEOUT });
        const wasOn = before.reportPageNumbers.value === "true";
        await expect(pageNumbers).toHaveAttribute(
          "aria-checked",
          String(wasOn),
        );
        await page
          .locator(`label[for="${await pageNumbers.getAttribute("id")}"]`)
          .click();
        await expect(pageNumbers).toHaveAttribute(
          "aria-checked",
          String(!wasOn),
        );
        await page.getByRole("button", { name: "Save", exact: true }).click();
        await expect(
          page.getByText(
            "Print defaults saved. New reports use them from now on.",
          ),
        ).toBeVisible({ timeout: UI_TIMEOUT });
        expect((await storedSettings(page)).reportPageNumbers.value).toBe(
          String(!wasOn),
        );
      });
    } finally {
      for (const setting of Object.values(before)) {
        await restore(page, setting);
      }
    }
  });

  test("the reports managed in code are listed only when asked, and the search finds them", async ({
    page,
  }) => {
    await page.goto(PAGE, { waitUntil: "domcontentloaded" });
    const list = page.getByTestId("report-list");
    const patient = list.getByTestId("report-patientCILNSP_vreduit");
    await expect(patient).toBeVisible({ timeout: NAV_TIMEOUT });
    await expect(patient).toContainText("Shipped default");
    await expect(list.getByTestId("report-statisticsReport")).toHaveCount(0);
    await expect(page.getByTestId("report-list-hidden")).toContainText(
      "managed in code and hidden",
    );

    await page.locator('label[for="report-list-show-all"]').click();
    const statistics = list.getByTestId("report-statisticsReport");
    await expect(statistics).toContainText("Statistics Report");
    await expect(statistics).toContainText("Managed in code");
    await expect(list.getByText("Report Print Queue")).toHaveCount(0);

    await page.getByRole("searchbox").fill("rejection");
    await expect(
      list.getByTestId("report-sampleRejectionReport"),
    ).toBeVisible();
    await expect(statistics).toHaveCount(0);
    await expect(patient).toHaveCount(0);
  });

  test("the list follows the Reports menu: an entry is listed exactly when the menu shows it", async ({
    page,
    baseURL,
  }) => {
    type MenuEntry = {
      menu: { elementId: string; isActive?: boolean };
      childMenus?: MenuEntry[];
    };
    const answer = await page.request.get(
      `${baseURL}/api/OpenELIS-Global/rest/menu`,
    );
    expect(answer.status()).toBe(200);
    const menu = (await answer.json()) as MenuEntry[];
    const shown = (entries: MenuEntry[], id: string): boolean | null => {
      for (const entry of entries) {
        const active = entry.menu.isActive !== false;
        if (entry.menu.elementId === id) {
          return active;
        }
        const below = shown(entry.childMenus || [], id);
        if (below !== null) {
          return active && below;
        }
      }
      return null;
    };

    await page.goto(PAGE, { waitUntil: "domcontentloaded" });
    const list = page.getByTestId("report-list");
    await expect(list.getByTestId("report-patientCILNSP_vreduit")).toBeVisible({
      timeout: NAV_TIMEOUT,
    });
    await page.locator('label[for="report-list-show-all"]').click();

    for (const [elementId, row] of [
      ["menu_reports_tatreport", "report-/TATReport"],
      ["menu_reports_vectorsurveillance", "report-/VectorSurveillanceReport"],
      ["menu_reports_export_general", "report-CIStudyExport"],
      ["menu_tb_patient_report", "report-TBPatientReport"],
    ]) {
      await expect(list.getByTestId(row), elementId).toHaveCount(
        shown(menu, elementId) ? 1 : 0,
      );
    }
    await expect(list.getByText("Management Overview")).toHaveCount(0);
  });

  test("a user without the Admin role neither opens the page nor reads or saves its settings", async ({
    page,
    browser,
    baseURL,
  }) => {
    const headers = { "X-CSRF-Token": await csrfToken(page) };
    const units = (await (
      await page.request.get(`${API}/rest/test-catalog/lab-units`)
    ).json()) as { id: string }[];
    expect(units.length, "a lab unit").toBeGreaterThan(0);
    const username = await createLabUnitUser(
      page,
      headers,
      String(units[0].id),
      "Results",
      "pwrm",
    );
    const paper = (await storedSettings(page)).reportPaperSize;
    const user = await signInAs(browser, baseURL!, username);
    try {
      await user.page.goto(PAGE, { waitUntil: "domcontentloaded" });
      await expect(user.page.locator("header")).toBeVisible({
        timeout: NAV_TIMEOUT,
      });
      await expect(
        user.page.getByRole("heading", { name: "Report Management" }),
      ).toHaveCount(0);

      expect(
        (await user.page.request.get(`${API}/rest/notifications`)).status(),
        "the user is signed in",
      ).toBe(200);
      const list = await user.page.request.get(
        `${API}/rest/PrintedReportsConfigurationMenu`,
      );
      expect(list.status()).toBe(401);
      expect(await list.json()).toMatchObject({ message: "Not Authorized" });
      const saved = await user.page.request.post(
        `${API}/rest/PrintedReportsConfiguration?ID=${paper.id}`,
        {
          headers: { "X-CSRF-Token": await csrfToken(user.page) },
          data: { paramName: "reportPaperSize", value: "Letter" },
        },
      );
      expect(saved.status()).toBe(401);
      expect(await saved.json()).toMatchObject({ message: "Not Authorized" });
      expect((await storedSettings(page)).reportPaperSize.value).toBe(
        paper.value,
      );
    } finally {
      await user.context.close();
    }
  });
});
