import { randomInt } from "node:crypto";
import type { Page } from "@playwright/test";
import { API_PREFIX } from "../../../helpers/admin-ui";
import { seedNumericTests } from "../../../helpers/analyzer-catalog-api";
import { test, expect } from "../../../helpers/test-base";
import { serverDateFormatter } from "../../../helpers/seed-vector-data";
import {
  LONG_TIMEOUT,
  NAV_TIMEOUT,
  UI_TIMEOUT,
} from "../../../helpers/timeouts";

/**
 * OGC-1797: Container Types. A white cap can be picked and keeps its colour;
 * a sample taken in a container counts toward it, in the list and in the
 * deactivation warning; and Edit on a row reached by scrolling the table
 * opens its form in view with the cursor on its name.
 */

const SAMPLE_TYPE = "Synthetic Drinking Water";

/** An environmental order whose one sample is taken in this container. */
async function orderInContainer(
  page: Page,
  containerTypeId: string,
  run: string,
) {
  const [seeded] = await seedNumericTests(
    page,
    run,
    [
      {
        name: `PW1797 pH ${run}`,
        loinc: `${randomInt(1_000_000, 9_000_000)}-${randomInt(0, 9)}`,
      },
    ],
    { testSection: "Biochemistry", sampleType: SAMPLE_TYPE },
  );
  const types = await (
    await page.request.get(`${API_PREFIX}/rest/environmental-sample-types`)
  ).json();
  const sampleType = types.find(
    (type: { value: string }) => type.value === SAMPLE_TYPE,
  );
  expect(sampleType, "the fixture's environmental sample type").toBeTruthy();
  const fmt = await serverDateFormatter(page);
  const today = fmt(fmt.todayIso);
  const token = await page.evaluate(() => localStorage.getItem("CSRF") || "");
  const generated = await page.request.get(
    `${API_PREFIX}/rest/SampleEntryGenerateScanProvider`,
    { headers: { "X-CSRF-Token": token } },
  );
  const labNo = (JSON.parse(await generated.text()).body as string) || "";
  expect(labNo, "a lab number was generated").toMatch(/^[A-Za-z0-9-]+$/);
  const sampleXML =
    `<?xml version="1.0" encoding="utf-8"?><samples requiredBy=''>` +
    `<sample sampleID='1' typeId='${sampleType.id}' sampleItemId='' date='${today}' time='07:30' ` +
    `collector='' collectionConditions='' quantity='' uom='' receivedDate='${today}' receivedTime='08:10' ` +
    `tests='${seeded.id}' testSectionMap='' testSampleTypeMap='' panels='' rejected='false' rejectReasonId='' ` +
    `initialConditionIds='' storageLocationId='' storageLocationType='' storagePositionCoordinate='' ` +
    `gpsLatitude='' gpsLongitude='' gpsAccuracy='' gpsCaptureMethod='' container='' containerTypeId='${containerTypeId}' ` +
    `locationDetails='' labPerformedSampling='false' collectionLocationId='' qcType='' qcParentSampleIndex='' qcExpectedValue=''/></samples>`;
  const saved = await page.request.post(
    `${API_PREFIX}/rest/SamplePatientEntry`,
    {
      headers: { "X-CSRF-Token": token },
      data: {
        orderEntryOnly: true,
        useReferral: false,
        rememberSiteAndRequester: false,
        referralItems: [],
        sampleTypes: null,
        patientUpdateStatus: "NO_ACTION",
        sampleXML,
        patientProperties: { patientPK: "", patientUpdateStatus: "NO_ACTION" },
        sampleOrderItems: {
          labNo,
          requestDate: today,
          receivedDateForDisplay: today,
          receivedTime: "08:10",
          priority: "ROUTINE",
          referringSiteId: "",
          providerId: "",
          programId: "",
          newRequesterName: `PW1797 Water Authority ${run}`,
          modified: true,
          sampleId: "",
          environmentalFields: {
            workflowType: "environmental",
            samplingSiteName: `PW1797 site ${run}`,
            samplingSiteCode: `PW1797-${run}`,
            collectionMethod: "PW1797 grab sample",
          },
        },
        initialSampleConditionList: [],
        testSectionList: [],
      },
    },
  );
  expect(
    saved.ok(),
    `order saved: ${saved.status()} ${(await saved.text()).slice(0, 250)}`,
  ).toBeTruthy();
}

test.describe("OGC-1797: Container Types leftovers", () => {
  test("a white cap is kept, a sample in a container counts, and Edit opens in view", async ({
    page,
  }) => {
    test.setTimeout(240_000);
    await page.setViewportSize({ width: 1347, height: 900 });
    const run = Math.random().toString(36).slice(2, 7);
    const code = `QA1797${run}`.toUpperCase();
    const name = `QA1797 bottle ${run}`;
    await page.goto("/MasterListsPage/ContainerTypes", {
      waitUntil: "domcontentloaded",
    });
    await expect(page.getByTestId("container-type-SST")).toBeVisible({
      timeout: NAV_TIMEOUT,
    });
    const row = page.getByTestId(`container-type-${code}`);

    await test.step("a white cap is picked and kept", async () => {
      await page.getByTestId("container-type-add").click();
      await page.getByLabel("Name *").fill(name);
      await page.getByLabel("Code *").fill(code);
      await page.locator("label[for=container-type-domain-CLINICAL]").click();
      await page
        .locator("label[for=container-type-domain-ENVIRONMENTAL]")
        .click();
      await page.getByRole("button", { name: "Pick a cap colour" }).click();
      await expect(page.locator("#container-type-colour")).toHaveValue(
        "#ffffff",
      );
      await page.getByLabel("Colour name").fill("White");
      const yields = page.locator("#container-type-yields-input");
      await yields.fill(SAMPLE_TYPE);
      await page
        .locator("#container-type-yields__menu [role=option]")
        .filter({ hasText: SAMPLE_TYPE })
        .first()
        .click();
      await yields.press("Escape");
      const saved = page.waitForResponse(
        (response) =>
          response.url().endsWith("/rest/container-types") &&
          response.request().method() === "POST",
        { timeout: LONG_TIMEOUT },
      );
      await page.getByTestId("container-type-save").click();
      const stored = await (await saved).json();
      expect(stored.capColourHex).toBe("#FFFFFF");
      await expect(row).toContainText("White", { timeout: UI_TIMEOUT });
      await expect(row).not.toContainText("None");
      await expect(row).toContainText(SAMPLE_TYPE);
      await expect(row.locator(".containerTypeSwatch")).toHaveCSS(
        "background-color",
        "rgb(255, 255, 255)",
      );
      await orderInContainer(page, String(stored.id), run);
    });

    await test.step("the sample taken in it is counted", async () => {
      await page.reload({ waitUntil: "domcontentloaded" });
      await expect(row).toContainText("Samples: 1", { timeout: NAV_TIMEOUT });
      await row
        .getByRole("button", { name: "Deactivate", exact: true })
        .click();
      await expect(page.getByTestId("container-type-usage")).toHaveText(
        "Used by 0 tests and 1 sample. Existing samples keep it; it can no longer be proposed or chosen.",
        { timeout: UI_TIMEOUT },
      );
      await page.getByRole("button", { name: "Cancel", exact: true }).click();
    });

    await test.step("Edit on a row reached by scrolling opens its form in view", async () => {
      const scroller = page.locator(".cds--data-table-content").first();
      await scroller.evaluate((element) => {
        element.scrollLeft = element.scrollWidth;
      });
      expect(
        await scroller.evaluate((element) => element.scrollLeft),
        "the table is scrolled to its Edit column",
      ).toBeGreaterThan(0);
      await row.getByRole("button", { name: "Edit", exact: true }).click();
      const nameField = page.getByLabel("Name *");
      await expect(nameField).toBeFocused();
      await expect(nameField).toHaveValue(name);
      await expect(nameField).toBeInViewport({ ratio: 1 });
      expect(await scroller.evaluate((element) => element.scrollLeft)).toBe(0);
      await page
        .locator(".containerTypeForm")
        .getByRole("button", { name: "Cancel", exact: true })
        .click();
    });

    await test.step("the container is deactivated again", async () => {
      await row
        .getByRole("button", { name: "Deactivate", exact: true })
        .click();
      await page
        .getByRole("button", { name: "danger Deactivate", exact: true })
        .click();
      await expect(row).toHaveCount(0, { timeout: UI_TIMEOUT });
    });
  });
});
