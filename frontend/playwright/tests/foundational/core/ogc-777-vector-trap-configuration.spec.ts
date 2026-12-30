import { randomInt } from "node:crypto";
import type { Page } from "@playwright/test";
import { API_PREFIX, apiPost } from "../../../helpers/admin-ui";
import { seedNumericTests } from "../../../helpers/analyzer-catalog-api";
import { chooseCarbonOption } from "../../../helpers/carbon-select";
import {
  addRequestingOrganization,
  seedVectorSite,
} from "../../../helpers/seed-vector-data";
import { test, expect } from "../../../helpers/test-base";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-777: a vector order asks for its trap once, in a Trap Configuration
 * section: the trap type (offered for every organism's sample type), traps
 * and nights deployed, the lure, when the traps were set and retrieved, and
 * the storage temperature. Trap type, traps and nights were asked on each
 * organism while the order keeps one value of each, so a second organism's
 * values were dropped without a word. A deployment that ends before it starts
 * and an unusual temperature are warned about; a time that is not hh:mm stops
 * Save until it is fixed.
 */

async function siteDayFirst(page: Page): Promise<boolean> {
  const response = await page.request.get(
    `${API_PREFIX}/rest/configuration-properties`,
  );
  const properties = await response.json();
  expect(
    properties?.DEFAULT_DATE_LOCALE,
    "the site's date locale",
  ).toBeTruthy();
  return properties.DEFAULT_DATE_LOCALE === "fr-FR";
}

const shown = (dayFirst: boolean, day: number, month: number, year: number) => {
  const dd = String(day).padStart(2, "0");
  const mm = String(month).padStart(2, "0");
  return dayFirst ? `${dd}/${mm}/${year}` : `${mm}/${dd}/${year}`;
};

async function vectorSampleType(page: Page, name: string): Promise<string> {
  const created = await page.request.post(
    `${API_PREFIX}/rest/SampleTypeCreate`,
    {
      headers: {
        "X-CSRF-Token": await page.evaluate(
          () => localStorage.getItem("CSRF") || "",
        ),
      },
      data: {
        formName: "sampleTypeCreateForm",
        sampleTypeEnglishName: name,
        sampleTypeFrenchName: name,
        description: name.slice(0, 40),
        domain: "VECTOR",
        active: true,
        microbiologyIsolate: false,
      },
    },
  );
  expect(created.status(), `the sample type ${name} is created`).toBe(200);
  const types = (await (
    await page.request.get(`${API_PREFIX}/rest/vector-sample-types`)
  ).json()) as Array<{ id: string; value: string }>;
  const type = types.find((candidate) => candidate.value === name);
  expect(type, `${name} is offered on vector orders`).toBeTruthy();
  return String(type!.id);
}

async function fillDate(page: Page, id: string, value: string) {
  const field = page.locator(`#${id}`);
  await field.fill(value);
  await field.press("Enter");
  await expect(field).toHaveValue(value, { timeout: UI_TIMEOUT });
}

test.describe("OGC-777 vector trap configuration", () => {
  test.describe.configure({ timeout: 300_000 });

  test("the trap is set once per order, warns about odd values, refuses a bad time, and is kept", async ({
    page,
  }) => {
    await page.goto("/", { waitUntil: "domcontentloaded" });
    const dayFirst = await siteDayFirst(page);
    const run = String(randomInt(10_000, 100_000));
    const culexName = `PW777 Culex pool ${run}`;
    const aedesName = `PW777 Aedes larvae ${run}`;
    const culex = await vectorSampleType(page, culexName);
    const aedes = await vectorSampleType(page, aedesName);
    const [culexTest] = await seedNumericTests(
      page,
      `${run}c`,
      [
        {
          name: `PW777 WNV ${run}`,
          loinc: `${randomInt(1_000_000, 9_000_000)}-${randomInt(0, 9)}`,
        },
      ],
      { testSection: "Biochemistry", sampleType: culexName },
    );
    const [aedesTest] = await seedNumericTests(
      page,
      `${run}a`,
      [
        {
          name: `PW777 DENV ${run}`,
          loinc: `${randomInt(1_000_000, 9_000_000)}-${randomInt(0, 9)}`,
        },
      ],
      { testSection: "Biochemistry", sampleType: aedesName },
    );
    const gravid = `PW777 Gravid trap ${run}`;
    const dipper = `PW777 Larval dipper ${run}`;
    const gravidTrap = (await apiPost(page, "/rest/admin/vector/trap-types", {
      name: gravid,
      description: gravid,
      active: true,
      sampleTypeIds: [Number(culex)],
    })) as { id: number };
    await apiPost(page, "/rest/admin/vector/trap-types", {
      name: dipper,
      description: dipper,
      active: true,
      sampleTypeIds: [Number(aedes)],
    });
    const site = await seedVectorSite(page, {
      code: `PW777-${run}`,
      name: `PW777 marsh edge ${run}`,
    });

    await page.goto("/order/vector/enter", { waitUntil: "domcontentloaded" });
    const labNumber = page.locator("#labNumber");
    await expect(labNumber).toBeVisible({ timeout: NAV_TIMEOUT });
    if (!(await labNumber.inputValue())) {
      await page.locator(".generate-link").click();
    }
    await expect(labNumber).not.toHaveValue("", { timeout: UI_TIMEOUT });
    const labNo = await labNumber.inputValue();

    await page.locator("#vec-site-search").fill(site.code);
    await page
      .locator(".search-results tr", { hasText: site.code })
      .getByRole("button", { name: "Select" })
      .click();
    await addRequestingOrganization(page, `PW777 Vector Programme ${run}`);

    const trapType = page.locator("#trap-type");
    await expect(trapType, "no trap type before a sample type").toBeDisabled({
      timeout: UI_TIMEOUT,
    });

    await chooseCarbonOption(page.locator("#sampleType-0"), culexName);
    await page.locator("#testSearch-0").fill(culexTest.name);
    await page.locator('label[for^="test-0-"]').first().click();
    await page.getByRole("button", { name: "Add Animal/Organism" }).click();
    await chooseCarbonOption(page.locator("#sampleType-1"), aedesName);
    await page.locator("#testSearch-1").fill(aedesTest.name);
    await page.locator('label[for^="test-1-"]').first().click();

    await expect(
      page.locator("#trapCount-0, #trapCount-1, #trapNights-1"),
      "the organisms no longer ask for the trap",
    ).toHaveCount(0);
    await expect(trapType).toBeEnabled();
    await expect(
      trapType.locator("option", { hasText: gravid }),
      "a trap type of the first organism's sample type",
    ).toHaveCount(1);
    await expect(
      trapType.locator("option", { hasText: dipper }),
      "a trap type of the second organism's sample type",
    ).toHaveCount(1);
    await trapType.selectOption({ label: gravid });

    await page.locator("#trap-lure").fill("BG-Lure and CO2");
    await page.locator("#trap-count").fill("4");
    await page.locator("#trap-nights").fill("2");

    await fillDate(
      page,
      "trap-vecDeploymentStart-date",
      shown(dayFirst, 5, 3, 2026),
    );
    await page.locator("#trap-vecDeploymentStart-time").fill("18:00");
    await fillDate(
      page,
      "trap-vecDeploymentEnd-date",
      shown(dayFirst, 4, 3, 2026),
    );
    await page.locator("#trap-vecDeploymentEnd-time").fill("06:30");
    const reversed = page
      .getByRole("status")
      .filter({ hasText: "Deployment end is before deployment start" });
    await expect(reversed).toBeVisible({ timeout: UI_TIMEOUT });
    await fillDate(
      page,
      "trap-vecDeploymentEnd-date",
      shown(dayFirst, 7, 3, 2026),
    );
    await expect(reversed).toHaveCount(0);

    const save = page.getByRole("button", { name: "Save", exact: true });
    const notice = page
      .getByRole("status")
      .filter({ hasText: "Required before saving" });
    await page.locator("#trap-vecDeploymentEnd-time").fill("25:00");
    await expect(notice).toContainText("trap deployment times as hh:mm", {
      timeout: UI_TIMEOUT,
    });
    await expect(save).toBeDisabled();
    await page.locator("#trap-vecDeploymentEnd-time").fill("06:30");
    await expect(page.getByText("trap deployment times as hh:mm")).toHaveCount(
      0,
    );

    const temperature = page.locator("#trap-storage-temperature");
    await temperature.fill("55");
    await expect(
      page.getByText("Outside the usual storage range of -80 to 40 °C"),
    ).toBeVisible({ timeout: UI_TIMEOUT });
    await temperature.fill("-20.5");
    await expect(
      page.getByText("Outside the usual storage range of -80 to 40 °C"),
    ).toHaveCount(0);

    await expect(save).toBeEnabled({ timeout: UI_TIMEOUT });
    await save.click();
    await expect(
      page.getByText(/Order \S+ has been saved\./).first(),
    ).toBeVisible({ timeout: NAV_TIMEOUT });

    const stored = (await (
      await page.request.get(
        `${API_PREFIX}/rest/order/search?labNumber=${encodeURIComponent(labNo)}`,
      )
    ).json()) as {
      sampleOrderItems: { environmentalFields: Record<string, string> };
    };
    expect(stored.sampleOrderItems.environmentalFields).toMatchObject({
      vecTrapTypeId: String(gravidTrap.id),
      vecTrapCount: "4",
      vecTrapNights: "2",
      vecLure: "BG-Lure and CO2",
      vecDeploymentStart: "2026-03-05T18:00",
      vecDeploymentEnd: "2026-03-07T06:30",
      vecStorageTemperatureC: "-20.5",
    });

    await page.goto(`/order/vector/enter?order=${encodeURIComponent(labNo)}`, {
      waitUntil: "domcontentloaded",
    });
    await expect(labNumber).toHaveValue(labNo, { timeout: NAV_TIMEOUT });
    await expect(trapType).toHaveValue(String(gravidTrap.id), {
      timeout: UI_TIMEOUT,
    });
    await expect(page.locator("#trap-lure")).toHaveValue("BG-Lure and CO2");
    await expect(page.locator("#trap-count")).toHaveValue("4");
    await expect(page.locator("#trap-nights")).toHaveValue("2");
    await expect(page.locator("#trap-vecDeploymentStart-date")).toHaveValue(
      shown(dayFirst, 5, 3, 2026),
    );
    await expect(page.locator("#trap-vecDeploymentStart-time")).toHaveValue(
      "18:00",
    );
    await expect(page.locator("#trap-vecDeploymentEnd-date")).toHaveValue(
      shown(dayFirst, 7, 3, 2026),
    );
    await expect(page.locator("#trap-vecDeploymentEnd-time")).toHaveValue(
      "06:30",
    );
    await expect(temperature).toHaveValue("-20.5");

    await trapType.selectOption("");
    await page.locator("#trap-count").fill("");
    await page.locator("#trap-nights").fill("");
    await expect(save).toBeEnabled({ timeout: UI_TIMEOUT });
    await save.click();
    await expect(
      page.getByText(/Order \S+ has been saved\./).first(),
    ).toBeVisible({ timeout: NAV_TIMEOUT });

    await page.goto(`/order/vector/enter?order=${encodeURIComponent(labNo)}`, {
      waitUntil: "domcontentloaded",
    });
    await expect(page.locator("#trap-lure")).toHaveValue("BG-Lure and CO2", {
      timeout: NAV_TIMEOUT,
    });
    await expect(trapType, "a cleared trap type stays cleared").toHaveValue("");
    await expect(page.locator("#trap-count")).toHaveValue("");
    await expect(page.locator("#trap-nights")).toHaveValue("");
    await expect(temperature).toHaveValue("-20.5");
  });
});
