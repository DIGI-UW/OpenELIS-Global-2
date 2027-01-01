import { randomInt } from "node:crypto";
import { test, expect, Page } from "../../../helpers/test-base";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";
import { csrfToken } from "../../../helpers/api-session";
import { createLabUnitUser, signInAs } from "../../../helpers/lab-unit-users";

/**
 * OGC-1015 slice 2: the maintenance log. A calibration of a balance is logged
 * from the Maintenance page with its certificate number and PDF; a file that is
 * not a PDF is refused before saving. The event is listed with its next due
 * date marked due soon and counted in the summary, its PDF is served, and the
 * person who logged it is told they cannot verify it. It is edited, then a
 * second user holding only the Validation role verifies it, which locks it: the
 * logger corrects it with a new event that names it. Both are archived after a
 * confirmation, shown with Show archived, and the verified one is unarchived.
 * The balance is created through the API and retired afterwards; the events are
 * archived so no due alert stays open.
 */

const API = "/api/OpenELIS-Global";

function isoDate(daysFromToday: number) {
  const date = new Date();
  date.setDate(date.getDate() + daysFromToday);
  const month = String(date.getMonth() + 1).padStart(2, "0");
  const day = String(date.getDate()).padStart(2, "0");
  return `${date.getFullYear()}-${month}-${day}`;
}

async function createBalance(page: Page, name: string): Promise<string> {
  return page.evaluate(
    async ({ api, name }) => {
      const csrf = localStorage.getItem("CSRF") || "";
      const kinds = await (
        await fetch(`${api}/rest/analyzer/instruments/kinds`, {
          credentials: "include",
        })
      ).json();
      const tests = await (
        await fetch(`${api}/rest/displayList/ALL_TESTS`, {
          credentials: "include",
        })
      ).json();
      const balance = kinds.find(
        (kind: { code?: string; label?: string }) =>
          kind.code === "BALANCE" || /balance/i.test(kind.label || ""),
      );
      const response = await fetch(`${api}/rest/analyzer/instruments`, {
        method: "POST",
        credentials: "include",
        headers: { "Content-Type": "application/json", "X-CSRF-Token": csrf },
        body: JSON.stringify({
          name,
          kindId: balance ? balance.id : "",
          usedForTestIds: [tests[0].id],
        }),
      });
      const body = await response.json();
      return String(body.id || "");
    },
    { api: API, name },
  );
}

async function post(page: Page, path: string) {
  await page.evaluate(
    async ({ api, path }) => {
      const csrf = localStorage.getItem("CSRF") || "";
      await fetch(`${api}${path}`, {
        method: "POST",
        credentials: "include",
        headers: { "Content-Type": "application/json", "X-CSRF-Token": csrf },
        body: "{}",
      });
    },
    { api: API, path },
  );
}

test.describe("OGC-1015 maintenance log", () => {
  let instrumentId = "";
  let eventId = "";
  let correctionId = "";

  test.afterEach(async ({ page }) => {
    if (correctionId) {
      await post(
        page,
        `/rest/analyzer/maintenance/events/${correctionId}/archive`,
      );
      correctionId = "";
    }
    if (eventId) {
      await post(page, `/rest/analyzer/maintenance/events/${eventId}/archive`);
      eventId = "";
    }
    if (instrumentId) {
      await post(page, `/rest/analyzer/analyzers/${instrumentId}/retire`);
      instrumentId = "";
    }
  });

  test("a calibration with its PDF is logged and edited, verified by a second person, corrected, archived and unarchived", async ({
    page,
    browser,
    baseURL,
  }) => {
    test.setTimeout(180_000);
    const suffix = randomInt(100000, 999999);
    const name = `PW Scale ${suffix}`;
    const certificateNumber = `CAL-${suffix}`;
    const performed = isoDate(-1);
    const nextDue = isoDate(3);

    await page.goto("/analyzers", {
      waitUntil: "domcontentloaded",
      timeout: NAV_TIMEOUT,
    });
    await expect(
      page.getByRole("heading", { name: "Instruments", exact: true }),
    ).toBeVisible({ timeout: NAV_TIMEOUT });
    instrumentId = await createBalance(page, name);
    expect(instrumentId).not.toBe("");

    await page.goto(`/analyzers/maintenance?analyzerId=${instrumentId}`, {
      waitUntil: "domcontentloaded",
      timeout: NAV_TIMEOUT,
    });
    await expect(
      page.getByRole("heading", { name: "Maintenance", exact: true }),
    ).toBeVisible({ timeout: NAV_TIMEOUT });
    await expect(
      page.getByTestId(`maintenance-scope-chip-${instrumentId}`),
    ).toContainText(name, { timeout: UI_TIMEOUT });
    await expect(page.getByTestId("maintenance-empty")).toBeVisible();

    const form = page.getByTestId("maintenance-event-form");

    await test.step("the form names what is missing and refuses a file that is not a PDF", async () => {
      await page.getByTestId("maintenance-log-new").click();
      await expect(
        form.getByRole("combobox", { name: "Instrument (required)" }),
      ).toHaveValue(new RegExp(name), { timeout: UI_TIMEOUT });
      await page.getByTestId("maintenance-save").click();
      await expect(form.getByText("Choose the event type.")).toBeVisible();
      await expect(form.getByText("Enter the date performed.")).toBeVisible();
      await page
        .getByTestId("maintenance-certificate-file")
        .locator("input[type='file']")
        .setInputFiles({
          name: "notes.txt",
          mimeType: "text/plain",
          buffer: Buffer.from("not a certificate"),
        });
      await expect(
        page.getByTestId("maintenance-certificate-file-error"),
      ).toHaveText("The certificate file must be a PDF.");
    });

    await test.step("the calibration is logged with its certificate", async () => {
      await page
        .getByTestId("maintenance-type")
        .selectOption({ label: "Calibration" });
      await page.getByTestId("maintenance-performedDate").fill(performed);
      await page.getByTestId("maintenance-performedDate").press("Tab");
      await page.getByTestId("maintenance-nextDueDate").fill(nextDue);
      await page.getByTestId("maintenance-nextDueDate").press("Tab");
      await page.getByTestId("maintenance-vendor").fill("PW Metrology");
      await page
        .getByTestId("maintenance-certificate-number")
        .fill(certificateNumber);
      await expect(
        page.getByTestId("maintenance-certificate-issuer"),
      ).toHaveValue("PW Metrology");
      await page
        .getByTestId("maintenance-certificate-file")
        .locator("input[type='file']")
        .setInputFiles({
          name: `${certificateNumber}.pdf`,
          mimeType: "application/pdf",
          buffer: Buffer.from(
            "%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF\n",
          ),
        });
      await expect(
        page.getByTestId("maintenance-certificate-file-error"),
      ).toHaveCount(0);

      const created = page.waitForResponse(
        (response) =>
          response.url().endsWith("/rest/analyzer/maintenance/events") &&
          response.request().method() === "POST",
      );
      const attached = page.waitForResponse(
        (response) =>
          /\/rest\/analyzer\/maintenance\/events\/\d+\/certificate$/.test(
            response.url(),
          ) && response.request().method() === "POST",
      );
      await page.getByTestId("maintenance-save").click();
      const body = await (await created).json();
      eventId = String(body.id || "");
      expect(eventId).not.toBe("");
      await attached;
      await expect(
        page.getByTestId("maintenance-notice-success"),
      ).toContainText("Event logged.", { timeout: UI_TIMEOUT });
      await expect(form).toBeHidden();
    });

    const row = () => page.getByTestId(`maintenance-row-${eventId}`);
    const detail = () => page.getByTestId(`maintenance-detail-${eventId}`);

    await test.step("it is listed due soon with its PDF and counted in the summary", async () => {
      await expect(row()).toContainText("Calibration", { timeout: UI_TIMEOUT });
      await expect(row()).toContainText("Completed");
      await expect(row()).toContainText(certificateNumber);
      await expect(row()).toContainText(nextDue);
      await expect(page.getByTestId(`maintenance-due-${eventId}`)).toHaveText(
        "Due soon",
      );
      await expect(
        page.getByTestId(`maintenance-pdf-${eventId}`),
      ).toBeVisible();
      await expect(page.getByTestId("maintenance-summary-shown")).toHaveText(
        "Events shown: 1",
      );
      await expect(page.getByTestId("maintenance-summary-due30")).toHaveText(
        "Due in the next 30 days: 1",
      );
      await expect(page.getByTestId("maintenance-summary-overdue")).toHaveText(
        "Overdue: 0",
      );

      const served = await page.evaluate(
        async ({ api, id }) => {
          const response = await fetch(
            `${api}/rest/analyzer/maintenance/events/${id}/certificate`,
            { credentials: "include" },
          );
          const text = await response.text();
          return {
            type: response.headers.get("content-type") || "",
            head: text.slice(0, 5),
          };
        },
        { api: API, id: eventId },
      );
      expect(served.type).toContain("application/pdf");
      expect(served.head).toBe("%PDF-");
    });

    await test.step("its logger is told they cannot verify it", async () => {
      await expect(detail()).toBeVisible();
      await expect(
        page.getByTestId("maintenance-detail-performer"),
      ).toContainText("PW Metrology");
      await expect(
        page.getByTestId("maintenance-detail-verified"),
      ).toContainText("Not verified");
      await expect(page.getByTestId("maintenance-verify-own")).toHaveText(
        "You cannot verify an event you performed or logged.",
      );
      await expect(page.getByTestId("maintenance-verify")).toHaveCount(0);
      await expect(
        page.getByTestId("maintenance-certificate-download"),
      ).toContainText(`${certificateNumber}.pdf`);
    });

    await test.step("its fields are edited", async () => {
      await page.getByTestId("maintenance-edit-fields").click();
      await expect(form).toBeVisible({ timeout: UI_TIMEOUT });
      await expect(
        page.getByTestId("maintenance-certificate-number"),
      ).toHaveValue(certificateNumber);
      await page
        .getByTestId("maintenance-notes")
        .fill("Recalibrated after the move to room 7.");
      await page.getByTestId("maintenance-save").click();
      await expect(
        page.getByTestId("maintenance-notice-success"),
      ).toContainText("Event updated.", { timeout: UI_TIMEOUT });
      await expect(page.getByTestId("maintenance-detail-notes")).toContainText(
        "Recalibrated after the move to room 7.",
      );
    });

    await test.step("a second person with the Validation role verifies it", async () => {
      const units = await (
        await page.request.get(`${API}/rest/test-catalog/lab-units`)
      ).json();
      const validator = await createLabUnitUser(
        page,
        { "X-CSRF-Token": await csrfToken(page) },
        String(units[0].id),
        "Validation",
        "pwmaint",
      );
      const second = await signInAs(browser, baseURL!, validator);
      try {
        await second.page.goto(
          `/analyzers/maintenance?analyzerId=${instrumentId}`,
          { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT },
        );
        const theirRow = second.page.getByTestId(`maintenance-row-${eventId}`);
        await expect(theirRow).toContainText("Calibration", {
          timeout: NAV_TIMEOUT,
        });
        await expect(
          second.page.getByTestId("maintenance-log-new"),
        ).toHaveCount(0);
        await second.page
          .getByTestId(`maintenance-row-edit-${eventId}`)
          .click();
        await expect(
          second.page.getByTestId("maintenance-archive"),
        ).toHaveCount(0);
        await second.page.getByTestId("maintenance-verify").click();
        await expect(
          second.page.getByTestId("maintenance-notice-success"),
        ).toContainText("Event verified.", { timeout: UI_TIMEOUT });
        await expect(
          second.page.getByTestId(`maintenance-verified-tag-${eventId}`),
        ).toBeVisible();
        await expect(
          second.page.getByTestId("maintenance-detail-verified"),
        ).toContainText(validator);
      } finally {
        await second.context.close();
      }
    });

    await test.step("the verified event is locked and corrected by a new event that names it", async () => {
      await page.reload({
        waitUntil: "domcontentloaded",
        timeout: NAV_TIMEOUT,
      });
      await expect(
        page.getByTestId(`maintenance-verified-tag-${eventId}`),
      ).toBeVisible({ timeout: NAV_TIMEOUT });
      await page.getByTestId(`maintenance-row-edit-${eventId}`).click();
      await expect(page.getByTestId("maintenance-edit-fields")).toHaveCount(0);
      await page.getByTestId("maintenance-log-correction").click();
      await expect(form).toContainText(
        `This event corrects the verified event of ${performed}.`,
        { timeout: UI_TIMEOUT },
      );
      await expect(
        page.getByTestId("maintenance-certificate-number"),
      ).toHaveValue(certificateNumber);
      await page
        .getByTestId("maintenance-certificate-number")
        .fill(`${certificateNumber}-R1`);
      const created = page.waitForResponse(
        (response) =>
          response.url().endsWith("/rest/analyzer/maintenance/events") &&
          response.request().method() === "POST",
      );
      await page.getByTestId("maintenance-save").click();
      correctionId = String((await (await created).json()).id || "");
      expect(correctionId).not.toBe("");
      await expect(
        page.getByTestId(`maintenance-row-${correctionId}`),
      ).toContainText(`${certificateNumber}-R1`, { timeout: UI_TIMEOUT });
      await expect(page.getByTestId("maintenance-detail-corrects")).toHaveText(
        /Corrects the event of/,
      );
      await expect(
        page.getByTestId("maintenance-detail-corrects"),
      ).toContainText(performed);
      await expect(page.getByTestId("maintenance-summary-due30")).toHaveText(
        "Due in the next 30 days: 1",
      );
    });

    await test.step("archiving asks first; with both events archived nothing is due", async () => {
      const archiveOpen = async (id: string) => {
        await page.getByTestId("maintenance-archive").click();
        const confirm = page.getByRole("dialog", {
          name: "Archive this event?",
        });
        await expect(confirm).toBeVisible();
        await confirm.getByRole("button", { name: /Archive event/ }).click();
        await expect(page.getByTestId(`maintenance-row-${id}`)).toHaveCount(0, {
          timeout: UI_TIMEOUT,
        });
      };
      await archiveOpen(correctionId);
      await expect(page.getByTestId("maintenance-summary-due30")).toHaveText(
        "Due in the next 30 days: 1",
      );
      await page.getByTestId(`maintenance-row-edit-${eventId}`).click();
      await archiveOpen(eventId);
      await expect(
        page.getByTestId("maintenance-notice-success"),
      ).toContainText("Event archived.");
      await expect(page.getByTestId("maintenance-empty")).toBeVisible();
      await expect(page.getByTestId("maintenance-summary-due30")).toHaveText(
        "Due in the next 30 days: 0",
      );
    });

    await test.step("Show archived lists both, and the verified event is unarchived", async () => {
      await page.locator("label[for='maintenance-show-archived']").click();
      await expect(
        page.getByTestId(`maintenance-archived-tag-${correctionId}`),
      ).toBeVisible({ timeout: UI_TIMEOUT });
      await expect(
        page.getByTestId(`maintenance-archived-tag-${eventId}`),
      ).toBeVisible();
      await expect(
        page.getByTestId("maintenance-detail-archived"),
      ).toBeVisible();
      await page.getByTestId("maintenance-unarchive").click();
      await expect(
        page.getByTestId("maintenance-notice-success"),
      ).toContainText("Event unarchived.", { timeout: UI_TIMEOUT });
      await expect(
        page.getByTestId(`maintenance-archived-tag-${eventId}`),
      ).toHaveCount(0);
      await expect(page.getByTestId("maintenance-summary-due30")).toHaveText(
        "Due in the next 30 days: 1",
      );
    });
  });
});
