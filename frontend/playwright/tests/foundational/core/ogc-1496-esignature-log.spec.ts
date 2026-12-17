import { Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import { csrfToken, withAuthedPage } from "../../../helpers/api-session";
import { isSettingOn, setSetting } from "../../../fixtures/esig-admin";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1496: the Electronic Signature Log shows signing times on the lab's
 * clock under a column that names the zone, on screen and in the CSV export,
 * names each subject in words and the Modified action, and in a browser west
 * of UTC shows the days it queries, each calendar icon inside its own half of
 * the range.
 */
test.use({ timezoneId: "America/Los_Angeles" });

const ESIG = "/api/OpenELIS-Global/rest/esig";
const USERNAME = process.env.TEST_USER || "admin";
const PASSWORD = process.env.TEST_PASS || "adminADMIN!";
const CERTIFICATION_TEXT =
  "I understand that by providing my login credentials, I am creating a legally " +
  "binding electronic signature that carries the same weight as my handwritten " +
  "signature. I certify that I am the sole owner of these credentials and that " +
  "I will not share them with anyone else.";

/** `yyyy-MM-dd HH:mm` of an instant on the clock of `timeZone`. */
function wallClock(instant: string | number, timeZone: string): string {
  const parts = Object.fromEntries(
    new Intl.DateTimeFormat("en-CA", {
      timeZone,
      year: "numeric",
      month: "2-digit",
      day: "2-digit",
      hour: "2-digit",
      minute: "2-digit",
      hourCycle: "h23",
    })
      .formatToParts(new Date(instant))
      .map((part) => [part.type, part.value]),
  );
  return `${parts.year}-${parts.month}-${parts.day} ${parts.hour}:${parts.minute}`;
}

async function isCertified(page: Page): Promise<boolean> {
  const response = await page.request.get(`${ESIG}/certified/${USERNAME}`);
  expect(response.status()).toBe(200);
  return Boolean((await response.json()).certified);
}

async function openLog(page: Page): Promise<URLSearchParams> {
  const logRequest = page.waitForRequest((request) =>
    request.url().includes("/rest/esig/log?"),
  );
  await page.goto("/qa/qms/e-signature-log", { timeout: NAV_TIMEOUT });
  return new URL((await logRequest).url()).searchParams;
}

test.describe.serial("Electronic Signature Log (OGC-1496)", () => {
  let esigWasOn = true;
  let wasCertified = true;
  let qcRecordId = 0;

  test.beforeAll(async ({ browser }) => {
    await withAuthedPage(browser, async (page) => {
      esigWasOn = await isSettingOn(page, "electronicSignatureEnabled");
      if (!esigWasOn) {
        await setSetting(page, "electronicSignatureEnabled", true);
      }
    });
  });

  test.afterAll(async ({ browser }) => {
    await withAuthedPage(browser, async (page) => {
      if (!wasCertified) {
        await page.goto("/", { waitUntil: "domcontentloaded" });
        await page.request.delete(`${ESIG}/admin/certifications/${USERNAME}`, {
          headers: { "X-CSRF-Token": await csrfToken(page) },
        });
      }
      if (!esigWasOn) {
        await setSetting(page, "electronicSignatureEnabled", false);
      }
    });
  });

  test("a Modified signature is listed on the lab's clock under a column naming the zone, with its subject in words", async ({
    page,
  }) => {
    await page.goto("/", {
      waitUntil: "domcontentloaded",
      timeout: NAV_TIMEOUT,
    });
    const headers = { "X-CSRF-Token": await csrfToken(page) };
    wasCertified = await isCertified(page);
    if (!wasCertified) {
      const certified = await page.request.post(`${ESIG}/certify`, {
        headers,
        data: {
          username: USERNAME,
          password: PASSWORD,
          certificationText: CERTIFICATION_TEXT,
        },
      });
      expect(certified.status(), "certify").toBe(200);
    }
    const recordId = Date.now();
    qcRecordId = recordId;
    const signed = await page.request.post(`${ESIG}/sign`, {
      headers,
      data: {
        username: USERNAME,
        password: PASSWORD,
        signatureMeaning: "MODIFIED",
        recordType: "QC_RESULT",
        recordId,
      },
    });
    expect(signed.status(), "sign").toBe(200);
    const signature = await signed.json();
    const signedOnNoResult = await page.request.post(`${ESIG}/sign`, {
      headers,
      data: {
        username: USERNAME,
        password: PASSWORD,
        signatureMeaning: "AUTHORED",
        recordType: "RESULT",
        recordId,
      },
    });
    expect(signedOnNoResult.status(), "sign a result id no analysis has").toBe(
      200,
    );

    const query = await openLog(page);
    const signedAtHeader = page.getByRole("columnheader", {
      name: /^Signed At \(/,
    });
    await expect(signedAtHeader).toBeVisible({ timeout: UI_TIMEOUT });
    const zone =
      /^Signed At \((.+)\)$/.exec(
        (await signedAtHeader.innerText()).trim(),
      )?.[1] ?? "";
    expect(zone, "the column names the lab's time zone").not.toBe("");

    const subject = `QC result ${recordId}`;
    const row = page.getByRole("row").filter({ hasText: subject });
    await expect(row).toHaveCount(1, { timeout: UI_TIMEOUT });
    const cells = row.getByRole("cell");
    await expect(cells.nth(0)).toHaveText(wallClock(signature.signedAt, zone));
    await expect(cells.nth(2)).toHaveText("Modified");
    await expect(cells.nth(3)).toHaveText(subject);
    await expect(
      page.getByRole("cell", { name: `Result ${recordId}`, exact: true }),
    ).toHaveCount(1);

    const csv = await page.request.get(
      `${ESIG}/log/export?fromDate=${query.get("fromDate")}&toDate=${query.get(
        "toDate",
      )}&meaning=MODIFIED&recordType=QC_RESULT`,
    );
    expect(csv.status()).toBe(200);
    const lines = (await csv.text()).split(/\r?\n/);
    expect(lines[0]).toBe(`Signed At (${zone}),Signer,Action,Subject,Reason`);
    expect(lines.find((line) => line.includes(subject))).toMatch(
      new RegExp(
        `^${wallClock(signature.signedAt, zone)}:\\d\\d,.*,Modified,${subject},$`,
      ),
    );
  });

  test("west of UTC the date range shows the days it queries, each calendar icon inside its own half", async ({
    page,
  }) => {
    const query = await openLog(page);
    await expect(page.locator("#esig-log-from")).toHaveValue(
      query.get("fromDate") ?? "",
      { timeout: UI_TIMEOUT },
    );
    await expect(page.locator("#esig-log-to")).toHaveValue(
      query.get("toDate") ?? "",
    );

    const boxes = await page
      .locator(".cds--date-picker--range")
      .first()
      .evaluate((range) => {
        const box = (element: Element) => {
          const rect = element.getBoundingClientRect();
          return { left: rect.left, right: rect.right };
        };
        return {
          inputs: Array.from(
            range.querySelectorAll("input.cds--date-picker__input"),
          ).map(box),
          icons: Array.from(
            range.querySelectorAll(".cds--date-picker__icon"),
          ).map(box),
        };
      });
    expect(boxes.inputs).toHaveLength(2);
    expect(boxes.inputs[0].right).toBeLessThanOrEqual(boxes.inputs[1].left + 1);
    expect(boxes.icons.length).toBeGreaterThan(0);
    boxes.icons.forEach((icon, index) => {
      expect(icon.left).toBeGreaterThanOrEqual(boxes.inputs[index].left);
      expect(icon.right).toBeLessThanOrEqual(boxes.inputs[index].right);
    });
  });

  test("the search finds a signature by the kind its Subject names", async ({
    page,
  }) => {
    await openLog(page);
    const searched = page.waitForRequest(
      (request) =>
        request.url().includes("/rest/esig/log?") &&
        new URL(request.url()).searchParams.get("text") === "qc RESULT",
    );
    await page
      .getByRole("searchbox", { name: "Search the log" })
      .fill("qc RESULT");
    await searched;
    await expect(
      page.getByRole("row").filter({ hasText: `QC result ${qcRecordId}` }),
    ).toHaveCount(1, { timeout: UI_TIMEOUT });
  });

  test("the Action filter offers Modified and Reviewed", async ({ page }) => {
    await openLog(page);
    await page.getByRole("combobox", { name: "Action" }).click();
    for (const name of [
      "Authored",
      "Modified",
      "Reviewed",
      "Validated & Released",
      "Rejected",
    ]) {
      await expect(page.getByRole("option", { name, exact: true })).toBeVisible(
        { timeout: UI_TIMEOUT },
      );
    }
  });
});
