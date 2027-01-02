import { test, expect } from "../../../helpers/test-base";
import { csrfToken } from "../../../helpers/api-session";
import {
  createLabUnitUser,
  notificationsOf,
  signInAs,
} from "../../../helpers/lab-unit-users";
import {
  seedOrderForPatient,
  seedPatient,
} from "../../../helpers/seed-patient-order";
import { escapeRegExp, shownLabNo } from "../../../helpers/lab-number";
import { enterResult } from "../../../helpers/unified-results-entry";
import { LONG_TIMEOUT } from "../../../helpers/timeouts";

/**
 * STAT order and result notices.
 *
 * A STAT order tells the Results users of each of its tests' lab units, in
 * app; a first result entered on a STAT order tells the validators of its lab
 * unit. Who is told follows each user's own lab-unit roles, never the session
 * of the person saving, and users of other lab units are not told. A
 * correction of a saved result is not a new result and tells no one again.
 *
 * User accounts are never deleted, so the four users the spec adds stay.
 */

const API = "/api/OpenELIS-Global";
const TC = `${API}/rest/test-catalog`;
const SERUM = "2";

test.describe("STAT priority notices", () => {
  test("a STAT order tells its lab unit's Results users, and its first result tells the unit's validators once", async ({
    page,
    browser,
    baseURL,
  }) => {
    test.setTimeout(300_000);
    const headers = { "X-CSRF-Token": await csrfToken(page) };
    const catalog = (await (
      await page.request.get(
        `${API}/rest/sample-type-tests?sampleType=${SERUM}`,
      )
    ).json()) as {
      tests?: { id: string; name: string; resultType?: string }[];
    };
    const numeric = (catalog.tests ?? []).filter((t) => t.resultType === "N");
    const chosen = numeric.find((t) => t.name === "GPT/ALAT") ?? numeric[0];
    expect(chosen, "a numeric Serum test").toBeTruthy();
    const testId = chosen!.id;
    const testName = chosen!.name;
    const info = await (
      await page.request.get(`${TC}/tests/${testId}/basic-info`)
    ).json();
    const unitId = String(info.labUnitId);
    const units = (await (
      await page.request.get(`${TC}/lab-units`)
    ).json()) as { id: string }[];
    const otherUnitId = units
      .map((u) => String(u.id))
      .find((id) => id !== unitId);
    expect(otherUnitId, "a second lab unit").toBeTruthy();
    const contexts: { close: () => Promise<void> }[] = [];

    try {
      const user = (unit: string, role: string) =>
        createLabUnitUser(page, headers, unit, role, "pwstat");
      const unitResults = await signInAs(
        browser,
        baseURL!,
        await user(unitId, "Results"),
      );
      contexts.push(unitResults.context);
      const otherResults = await signInAs(
        browser,
        baseURL!,
        await user(otherUnitId!, "Results"),
      );
      contexts.push(otherResults.context);
      const unitValidator = await signInAs(
        browser,
        baseURL!,
        await user(unitId, "Validation"),
      );
      contexts.push(unitValidator.context);
      const otherValidator = await signInAs(
        browser,
        baseURL!,
        await user(otherUnitId!, "Validation"),
      );
      contexts.push(otherValidator.context);

      const patient = await seedPatient(page);
      const labNo = await seedOrderForPatient(page, patient, {
        sampleTypeId: SERUM,
        testIds: [testId],
        priority: "STAT",
      });

      const orderNotices = (messages: string[]) =>
        messages.filter(
          (m) =>
            m.startsWith("STAT priority Order") &&
            shownLabNo(labNo).test(m) &&
            m.endsWith(testName),
        );
      await expect
        .poll(
          async () => orderNotices(await notificationsOf(unitResults.page)),
          {
            timeout: LONG_TIMEOUT,
          },
        )
        .toHaveLength(1);
      expect(
        orderNotices(await notificationsOf(otherResults.page)),
        "a Results user of another lab unit is not told",
      ).toHaveLength(0);

      const resultNotices = (messages: string[]) =>
        messages.filter(
          (m) =>
            m.startsWith("STAT priority Test Results") &&
            new RegExp(
              `${shownLabNo(labNo).source} - ${escapeRegExp(testName)}$`,
            ).test(m),
        );
      expect(
        resultNotices(await notificationsOf(unitValidator.page)),
        "no result notice before a result is entered",
      ).toHaveLength(0);

      await enterResult(page, labNo, "30");
      await expect
        .poll(
          async () => resultNotices(await notificationsOf(unitValidator.page)),
          { timeout: LONG_TIMEOUT },
        )
        .toHaveLength(1);
      expect(
        resultNotices(await notificationsOf(otherValidator.page)),
        "a validator of another lab unit is not told",
      ).toHaveLength(0);

      await enterResult(page, labNo, "31");
      expect(
        resultNotices(await notificationsOf(unitValidator.page)),
        "a correction is not a new result",
      ).toHaveLength(1);
    } finally {
      for (const context of contexts) {
        await context.close();
      }
    }
  });
});
