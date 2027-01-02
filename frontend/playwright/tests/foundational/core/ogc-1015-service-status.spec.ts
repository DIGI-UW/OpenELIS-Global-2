import { randomInt } from "node:crypto";
import { test, expect, Page } from "../../../helpers/test-base";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";
import { csrfToken } from "../../../helpers/api-session";
import { createLabUnitUser, signInAs } from "../../../helpers/lab-unit-users";

/**
 * OGC-1015 slice 3: required checks and service status. A Global Administrator
 * requires a certificate-based calibration of a new balance that takes it out
 * of service when overdue: the balance is out of service at once, because the
 * calibration was never done, and the Instruments list says so when filtered
 * by status. Logging a Completed calibration then needs its certificate number
 * and Valid until date; once they are given the balance is back in service. A
 * second user holding only the Validation role takes it out of service with a
 * note and returns it. The check is deactivated after a confirmation. The
 * balance is created through the API and retired afterwards, which resolves any
 * alert it raised; the event is archived.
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

test.describe("OGC-1015 service status", () => {
  let instrumentId = "";
  let eventId = "";

  test.afterEach(async ({ page }) => {
    if (eventId) {
      await post(page, `/rest/analyzer/maintenance/events/${eventId}/archive`);
      eventId = "";
    }
    if (instrumentId) {
      await post(page, `/rest/analyzer/analyzers/${instrumentId}/retire`);
      instrumentId = "";
    }
  });

  test("a required check takes a balance out of service until it is done, and a second person takes it out and returns it", async ({
    page,
    browser,
    baseURL,
  }) => {
    test.setTimeout(180_000);
    const suffix = randomInt(100000, 999999);
    const name = `PW Status Balance ${suffix}`;
    const certificateNumber = `CAL-${suffix}`;
    const validUntil = isoDate(200);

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
    const panel = page.getByTestId("service-status-panel");
    await expect(panel.getByTestId("service-status-name")).toHaveText(name, {
      timeout: UI_TIMEOUT,
    });
    await expect(panel.getByTestId("service-status-tag")).toHaveText(
      "In service",
    );
    await expect(panel.getByTestId("required-checks-empty")).toBeVisible();

    await test.step("a required certificate check never done takes it out of service", async () => {
      await panel.getByTestId("required-check-add").click();
      const form = panel.getByTestId("required-check-form");
      await form.getByTestId("required-check-save").click();
      await expect(form.getByText("Choose the event type.")).toBeVisible();
      await form
        .getByTestId("required-check-type")
        .selectOption({ label: "Calibration" });
      await form.getByText("Certificate validity", { exact: true }).click();
      await expect(form.getByTestId("required-check-interval")).toHaveCount(0);
      await form
        .getByText("Out of service when overdue", { exact: true })
        .click();
      await expect(form.getByTestId("required-check-oos")).toHaveAttribute(
        "aria-checked",
        "true",
      );
      await form.getByTestId("required-check-save").click();

      await expect(panel.getByTestId("service-status-tag")).toHaveText(
        "Out of service",
        { timeout: UI_TIMEOUT },
      );
      await expect(
        panel.getByTestId("service-status-reason-neverDone"),
      ).toContainText("Calibration has never been done (required since");
      await expect(panel.getByTestId("required-checks-table")).toContainText(
        "Never done",
      );
    });

    await test.step("the Instruments list shows it among those out of service", async () => {
      await page.goto("/analyzers?serviceStatus=OUT_OF_SERVICE", {
        waitUntil: "domcontentloaded",
        timeout: NAV_TIMEOUT,
      });
      await expect(
        page.getByTestId(`analyzer-service-status-${instrumentId}`),
      ).toContainText("Out of service", { timeout: NAV_TIMEOUT });
      await expect(
        page.getByTestId(`analyzer-service-reason-${instrumentId}`),
      ).toContainText("Calibration has never been done");
      await expect(
        page.getByTestId(`analyzer-next-due-${instrumentId}`),
      ).toHaveText("Calibration: never done");
    });

    await test.step("a Completed calibration needs its certificate and brings it back into service", async () => {
      await page.goto(`/analyzers/maintenance?analyzerId=${instrumentId}`, {
        waitUntil: "domcontentloaded",
        timeout: NAV_TIMEOUT,
      });
      await expect(panel.getByTestId("service-status-tag")).toHaveText(
        "Out of service",
        { timeout: UI_TIMEOUT },
      );
      await page.getByTestId("maintenance-log-new").click();
      await page
        .getByTestId("maintenance-type")
        .selectOption({ label: "Calibration" });
      await expect(
        page.getByTestId("maintenance-certificate-legend"),
      ).toContainText("required");
      await page.getByTestId("maintenance-performedDate").fill(isoDate(0));
      await page.getByTestId("maintenance-performedDate").press("Tab");
      await page.getByTestId("maintenance-save").click();
      await expect(
        page.getByText(
          "A certificate-based check needs the certificate number.",
        ),
      ).toBeVisible();
      await expect(
        page.getByText("A certificate-based check needs the valid-until date."),
      ).toBeVisible();

      await page
        .getByTestId("maintenance-certificate-number")
        .fill(certificateNumber);
      await page.getByTestId("maintenance-nextDueDate").fill(validUntil);
      await page.getByTestId("maintenance-nextDueDate").press("Tab");
      const created = page.waitForResponse(
        (response) =>
          response.url().endsWith("/rest/analyzer/maintenance/events") &&
          response.request().method() === "POST",
      );
      await page.getByTestId("maintenance-save").click();
      eventId = String((await (await created).json()).id || "");
      expect(eventId).not.toBe("");

      await expect(panel.getByTestId("service-status-tag")).toHaveText(
        "In service",
        { timeout: UI_TIMEOUT },
      );
      await expect(panel.getByTestId("service-status-no-reason")).toBeVisible();
      await expect(panel.getByTestId("required-checks-table")).toContainText(
        validUntil,
      );
      await expect(panel.getByTestId("required-checks-table")).toContainText(
        "Current",
      );
    });

    await test.step("a second person with the Validation role takes it out with a note and returns it", async () => {
      const units = await (
        await page.request.get(`${API}/rest/test-catalog/lab-units`)
      ).json();
      const validator = await createLabUnitUser(
        page,
        { "X-CSRF-Token": await csrfToken(page) },
        String(units[0].id),
        "Validation",
        "pwstatus",
      );
      const second = await signInAs(browser, baseURL!, validator);
      try {
        await second.page.goto(
          `/analyzers/maintenance?analyzerId=${instrumentId}`,
          { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT },
        );
        const theirPanel = second.page.getByTestId("service-status-panel");
        await expect(theirPanel.getByTestId("service-status-tag")).toHaveText(
          "In service",
          { timeout: NAV_TIMEOUT },
        );
        await expect(
          theirPanel.getByTestId("required-check-add"),
        ).toBeDisabled();

        await theirPanel.getByTestId("service-status-take-out").click();
        await theirPanel.getByTestId("service-status-take-out-confirm").click();
        await expect(
          theirPanel.getByText("Say why the instrument is out of service."),
        ).toBeVisible();
        await theirPanel
          .getByTestId("service-status-note")
          .fill("Display cracked after a fall");
        await theirPanel.getByTestId("service-status-take-out-confirm").click();

        await expect(theirPanel.getByTestId("service-status-tag")).toHaveText(
          "Out of service",
          { timeout: UI_TIMEOUT },
        );
        await expect(
          theirPanel.getByTestId("service-status-reason-manual"),
        ).toContainText(": Display cracked after a fall");
        await expect(
          theirPanel.getByTestId("service-status-notice"),
        ).toContainText(`${name} is out of service.`);

        await theirPanel.getByTestId("service-status-return").click();
        await expect(theirPanel.getByTestId("service-status-tag")).toHaveText(
          "In service",
          { timeout: UI_TIMEOUT },
        );
        await expect(
          theirPanel.getByTestId("service-status-notice"),
        ).toContainText(`${name} is back in service.`);
      } finally {
        await second.context.close();
      }
    });

    await test.step("the check is deactivated only after the confirmation", async () => {
      await page.reload({ waitUntil: "domcontentloaded" });
      await panel
        .getByTestId("required-checks-table")
        .locator("[data-testid^='required-check-deactivate-']")
        .first()
        .click({ timeout: UI_TIMEOUT });
      const dialog = page.getByRole("dialog", {
        name: "Deactivate this check?",
      });
      await expect(dialog).toContainText(
        "Calibration stops counting toward the service status.",
      );
      await dialog.getByRole("button", { name: /Deactivate$/ }).click();
      await expect(panel.getByTestId("required-checks-empty")).toBeVisible({
        timeout: UI_TIMEOUT,
      });
      await expect(panel.getByTestId("service-status-tag")).toHaveText(
        "In service",
      );
    });
  });
});
