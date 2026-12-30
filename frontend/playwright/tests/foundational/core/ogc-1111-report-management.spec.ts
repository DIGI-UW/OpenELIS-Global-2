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

const HEADER_LINES = ["labDirectorName", "labDirectorTitle"] as const;
const RIGHT_LOGO = "headerRightImage";

async function storedLines(page: Page): Promise<Record<string, Stored>> {
  const response = await page.request.get(
    `${API}/rest/PrintedReportsConfigurationMenu`,
  );
  expect(response.status()).toBe(200);
  const rows = (await response.json()).menuList as {
    id: string;
    name: string;
    value: string | null;
  }[];
  return Object.fromEntries(
    rows
      .filter((row) => (HEADER_LINES as readonly string[]).includes(row.name))
      .map((row) => [row.name, { id: row.id, value: row.value ?? "" }]),
  );
}

/** The stored image of a setting as a data URL, or "" when there is none. */
async function storedImage(page: Page, name: string): Promise<string> {
  const response = await page.request.get(
    `${API}/dbImage/siteInformation/${name}`,
  );
  expect(response.status()).toBe(200);
  return ((await response.json()) as { value?: string }).value || "";
}

/** Puts an image setting back: the stored bytes again, or no image. */
async function restoreImage(page: Page, name: string, dataUrl: string) {
  const multipart: Record<
    string,
    string | { name: string; mimeType: string; buffer: Buffer }
  > = { logoName: name, removeImage: dataUrl ? "false" : "true" };
  if (dataUrl) {
    multipart.logoFile = {
      name: "restored.png",
      mimeType: "image/png",
      buffer: Buffer.from(dataUrl.split(",")[1], "base64"),
    };
  }
  const response = await page.request.post(`${API}/rest/logoUpload`, {
    headers: { "X-CSRF-Token": await csrfToken(page) },
    multipart,
  });
  expect(response.status()).toBe(200);
}

/** A plain PNG of the given size, drawn by the browser. */
async function pngOf(page: Page, width: number, height: number) {
  const base64 = await page.evaluate(
    ([w, h]) => {
      const canvas = document.createElement("canvas");
      canvas.width = w;
      canvas.height = h;
      const context = canvas.getContext("2d")!;
      context.fillStyle = "#0f62fe";
      context.fillRect(0, 0, w, h);
      return canvas.toDataURL("image/png").split(",")[1];
    },
    [width, height],
  );
  return Buffer.from(base64, "base64");
}

/** The pixel sizes of the images a PDF embeds, as "width x height". */
function imageSizesOf(pdf: Buffer): string[] {
  const source = pdf.toString("latin1");
  const sizes: string[] = [];
  const pattern =
    /\/Height (\d+)[^]{0,300}?\/Width (\d+)|\/Width (\d+)[^]{0,300}?\/Height (\d+)/g;
  for (const match of source.matchAll(pattern)) {
    sizes.push(
      match[1] ? `${match[2]}x${match[1]}` : `${match[3]}x${match[4]}`,
    );
  }
  return sizes;
}

async function textOf(pdf: Buffer): Promise<string> {
  const document = await getDocument({
    data: new Uint8Array(pdf),
    useSystemFonts: true,
  }).promise;
  try {
    const pages: string[] = [];
    for (let index = 1; index <= document.numPages; index++) {
      const content = await (await document.getPage(index)).getTextContent();
      pages.push(
        content.items.map((item) => ("str" in item ? item.str : "")).join(" "),
      );
    }
    return pages.join(" ").replace(/\s+/g, " ");
  } finally {
    await document.destroy();
  }
}

async function openPatientReportRow(page: Page) {
  await page.goto(PAGE, { waitUntil: "domcontentloaded" });
  const edit = page.getByRole("button", {
    name: "Edit Patient Status Report",
  });
  await expect(edit).toBeVisible({ timeout: NAV_TIMEOUT });
  await edit.click();
  const row = page.getByTestId("patient-report-settings");
  await expect(row.getByLabel("Lab director name")).toBeVisible({
    timeout: UI_TIMEOUT,
  });
  await expect(edit).toBeDisabled();
  return row;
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

  test("an administrator replaces the right logo and the director lines, and the next patient report prints them", async ({
    page,
  }) => {
    test.setTimeout(300_000 * TIMEOUT_SCALE);
    const lines = await storedLines(page);
    expect(Object.keys(lines).sort()).toEqual([...HEADER_LINES].sort());
    const logo = await storedImage(page, RIGHT_LOGO);
    const stamp = Date.now().toString(36).toUpperCase();
    const name = `Dr. Walk ${stamp}`;
    const title = `MD, Head ${stamp}`;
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

      const row = await openPatientReportRow(page);
      const slot = row.getByTestId(`image-${RIGHT_LOGO}`);
      const uploads: string[] = [];
      page.on("request", (request) => {
        if (request.url().includes("/rest/logoUpload")) {
          uploads.push(request.url());
        }
      });

      await test.step("a file that is not an image is refused before any upload", async () => {
        await slot.locator('input[type="file"]').setInputFiles({
          name: "notes.txt",
          mimeType: "text/plain",
          buffer: Buffer.from("not an image"),
        });
        await expect(slot).toContainText("Choose a PNG or JPEG image.");
        expect(uploads).toHaveLength(0);
      });

      await test.step("an image the server refuses keeps the stored one and says why", async () => {
        const refused = page.waitForResponse(
          (response) =>
            response.url().includes("/rest/logoUpload") &&
            response.request().method() === "POST",
        );
        await slot.locator('input[type="file"]').setInputFiles({
          name: "tiny.png",
          mimeType: "image/png",
          buffer: await pngOf(page, 32, 32),
        });
        expect((await refused).status()).toBe(400);
        await expect(slot).toContainText(
          "The image was not saved: Logo must be at least 64×64 pixels",
          { timeout: UI_TIMEOUT },
        );
        expect(await storedImage(page, RIGHT_LOGO)).toBe(logo);
      });

      await test.step("a new right logo saves at once and shows as stored", async () => {
        const saved = page.waitForResponse(
          (response) =>
            response.url().includes("/rest/logoUpload") &&
            response.request().method() === "POST",
        );
        await slot.locator('input[type="file"]').setInputFiles({
          name: "right-logo.png",
          mimeType: "image/png",
          buffer: await pngOf(page, 137, 91),
        });
        expect((await saved).status()).toBe(200);
        await expect(
          slot.getByText("Right header logo saved. The next report uses it."),
        ).toBeVisible({ timeout: UI_TIMEOUT });
        await expect(
          slot.getByRole("img", { name: "Right header logo as stored" }),
        ).toBeVisible();
        expect(await storedImage(page, RIGHT_LOGO)).not.toBe(logo);
      });

      await test.step("the director lines save together and close the row", async () => {
        await row.getByLabel("Lab director name").fill(name);
        await row.getByLabel("Lab director title").fill(title);
        await row.getByRole("button", { name: "Save", exact: true }).click();
        await expect(
          page.getByText(
            /Saved 2 of \d+ header lines\. The next patient report uses them\./,
          ),
        ).toBeVisible({ timeout: UI_TIMEOUT });
        await expect(page.getByTestId("patient-report-settings")).toHaveCount(
          0,
        );
        const stored = await storedLines(page);
        expect(stored.labDirectorName.value).toBe(name);
        expect(stored.labDirectorTitle.value).toBe(title);
      });

      await test.step("the next patient report prints the director line and the logo", async () => {
        const pdf = await printedReport(page, accession);
        expect((await textOf(pdf)).replace(/\s+/g, "")).toContain(
          `Lab director: ${name}, ${title}`.replace(/\s+/g, ""),
        );
        expect(imageSizesOf(pdf)).toContain("137x91");
      });

      await test.step("History lists the change under the setting's name", async () => {
        await openPatientReportRow(page);
        await page.getByRole("link", { name: "History", exact: true }).click();
        await expect(page).toHaveURL(
          /\/qa\/qms\/audit-trail\?type=system&entityType=site_information$/,
          { timeout: NAV_TIMEOUT },
        );
        await expect(
          page
            .getByRole("row")
            .filter({ hasText: `(labDirectorName)` })
            .filter({ hasText: name })
            .first(),
        ).toBeVisible({ timeout: NAV_TIMEOUT });
      });
    } finally {
      for (const setting of Object.values(lines)) {
        await restore(page, setting);
      }
      await restoreImage(page, RIGHT_LOGO, logo);
    }
  });

  test("the old Printed Report Configuration address opens Report Management, and closing unsaved lines asks first", async ({
    page,
  }) => {
    await page.goto("/MasterListsPage/PrintedReportsConfigurationMenu", {
      waitUntil: "domcontentloaded",
    });
    await expect(page).toHaveURL(new RegExp(`${PAGE}$`), {
      timeout: NAV_TIMEOUT,
    });
    await expect(
      page.getByRole("heading", { name: "Report Management" }),
    ).toBeVisible({ timeout: NAV_TIMEOUT });
    await expect(page.locator('[data-cy="sampleEntryConfigMenu"]')).toHaveCount(
      1,
    );
    await expect(
      page.locator('[data-cy="printedReportsConfigMenu"]'),
    ).toHaveCount(0);

    const before = await storedLines(page);
    const row = await openPatientReportRow(page);
    const titleField = row.getByLabel("Lab director title");
    await titleField.fill(`${before.labDirectorTitle.value} unsaved`);
    await row.getByRole("button", { name: "Cancel", exact: true }).click();
    const confirm = page.getByRole("dialog", { name: "Discard changes?" });
    await expect(confirm).toBeVisible();
    await confirm.getByRole("button", { name: "Keep editing" }).click();
    await expect(confirm).toBeHidden();
    await expect(titleField).toHaveValue(
      `${before.labDirectorTitle.value} unsaved`,
    );

    await row.getByRole("button", { name: "Cancel", exact: true }).click();
    await confirm.getByRole("button", { name: /Discard$/ }).click();
    await expect(page.getByTestId("patient-report-settings")).toHaveCount(0);
    expect((await storedLines(page)).labDirectorTitle.value).toBe(
      before.labDirectorTitle.value,
    );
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

      const logo = await storedImage(page, RIGHT_LOGO);
      const upload = await user.page.request.post(`${API}/rest/logoUpload`, {
        headers: { "X-CSRF-Token": await csrfToken(user.page) },
        multipart: { logoName: RIGHT_LOGO, removeImage: "true" },
      });
      expect(upload.status()).toBe(403);
      expect(await storedImage(page, RIGHT_LOGO)).toBe(logo);
    } finally {
      await user.context.close();
    }
  });
});
