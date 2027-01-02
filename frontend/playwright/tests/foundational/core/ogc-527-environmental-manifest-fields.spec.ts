import { randomInt } from "node:crypto";
import type { Page } from "@playwright/test";
import { seedNumericTests } from "../../../helpers/analyzer-catalog-api";
import {
  addRequestingOrganization,
  seedVectorSite,
} from "../../../helpers/seed-vector-data";
import { test, expect } from "../../../helpers/test-base";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-527: on the environmental Enter Order page, the Per-Sample Manifest's
 * Sample Type box was squeezed to a few characters and its open list was cut
 * off by the table's scroll area, so only the first option could be read.
 * The list now opens above the table at the box's width with long names
 * wrapped, the Sample Type, Container and Sampling Site columns are as wide
 * as their longest choice, and each box's tooltip holds its whole value. The
 * names seeded here end in digits, which all have the same width, so every
 * run measures the same text.
 */

const SAMPLE_TYPE = "Synthetic Drinking Water";

type Measured = { text: string; need: number; room: number };

/** The chosen text's width against the room the control leaves for it. */
async function measure(page: Page, id: string): Promise<Measured> {
  return page.evaluate((controlId) => {
    const control = document.getElementById(controlId) as
      | HTMLInputElement
      | HTMLSelectElement;
    const style = getComputedStyle(control);
    const text =
      control instanceof HTMLSelectElement
        ? control.options[control.selectedIndex].text
        : control.value;
    const context = document.createElement("canvas").getContext("2d");
    context!.font = style.font;
    const room =
      control.getBoundingClientRect().width -
      parseFloat(style.paddingLeft) -
      parseFloat(style.paddingRight) -
      parseFloat(style.borderLeftWidth) -
      parseFloat(style.borderRightWidth);
    return {
      text,
      need: Math.ceil(context!.measureText(text).width),
      room: Math.floor(room),
    };
  }, id);
}

async function expectShownWhole(page: Page, id: string) {
  const measured = await measure(page, id);
  expect(
    measured.need,
    `"${measured.text}" fits the ${id} box (${measured.room}px of room)`,
  ).toBeLessThanOrEqual(measured.room);
}

test.describe("OGC-527 environmental manifest fields", () => {
  test.describe.configure({ timeout: 240_000 });

  test("the Sample Type list opens whole above the table, the row shows its values whole, and the order saves", async ({
    page,
  }) => {
    await page.goto("/", { waitUntil: "domcontentloaded" });
    const run = String(randomInt(10_000, 100_000));
    const [seededTest] = await seedNumericTests(
      page,
      run,
      [
        {
          name: `PW527 Lead ${run}`,
          loinc: `${randomInt(1_000_000, 9_000_000)}-${randomInt(0, 9)}`,
        },
      ],
      { testSection: "Biochemistry", sampleType: SAMPLE_TYPE },
    );
    const site = await seedVectorSite(page, {
      code: `PW527-${run}`,
      name: `PW527 river intake ${run}`,
    });

    await page.goto("/order/environmental/enter", {
      waitUntil: "domcontentloaded",
    });
    await expect(page.locator("#labNumber")).not.toHaveValue("", {
      timeout: NAV_TIMEOUT,
    });
    const labNo = await page.locator("#labNumber").inputValue();

    await page.locator("#vec-site-search").fill(site.code);
    await page
      .locator(".search-results tr", { hasText: site.code })
      .getByRole("button", { name: "Select" })
      .click();
    await addRequestingOrganization(page, `PW527 Water Authority ${run}`);

    const sampleType = page.locator("#sampleType-0");
    await expect(sampleType).toBeVisible({ timeout: UI_TIMEOUT });

    await sampleType.click();
    const menuId = await sampleType.getAttribute("aria-controls");
    const menu = page.locator(`[id="${menuId}"]`);
    const options = menu.locator(".cds--list-box__menu-item");
    await expect(options.first()).toBeVisible({ timeout: UI_TIMEOUT });
    const listed = await menu.evaluate((list) => {
      const items = [...list.querySelectorAll(".cds--list-box__menu-item")];
      return {
        position: getComputedStyle(list).position,
        unreadable: items
          .filter((item) => {
            const box = item.getBoundingClientRect();
            const top = document.elementFromPoint(
              box.x + box.width / 2,
              box.y + box.height / 2,
            );
            return !item.contains(top);
          })
          .map((item) => item.textContent),
        count: items.length,
      };
    });
    expect(listed.count, "the list offers sample types").toBeGreaterThan(0);
    expect(listed.position, "the list floats above the table").toBe("fixed");
    expect(listed.unreadable, "every option is on top and readable").toEqual(
      [],
    );
    await options.filter({ hasText: SAMPLE_TYPE }).click();
    await expect(sampleType).toHaveValue(SAMPLE_TYPE);
    await expectShownWhole(page, "sampleType-0");
    await expect(sampleType).toHaveAttribute("title", SAMPLE_TYPE);

    const container = page.locator("#container-0");
    const longestContainer = await container.evaluate(
      (select: HTMLSelectElement) =>
        [...select.options]
          .map((option) => option.text)
          .reduce((longest, text) =>
            text.length > longest.length ? text : longest,
          ),
    );
    await container.selectOption({ label: longestContainer });
    await expectShownWhole(page, "container-0");
    await expect(container).toHaveAttribute("title", longestContainer);

    const sampleSite = page.locator("#sample-site-0");
    await sampleSite.selectOption(String(site.id));
    await expectShownWhole(page, "sample-site-0");
    await expect(sampleSite).toHaveAttribute(
      "title",
      `${site.name} (${site.code})`,
    );

    await page.locator("#locationDetails-0").fill("Inlet");

    await page
      .locator("tr.env-manifest-row")
      .first()
      .getByRole("button", { name: /Tests & Panels/ })
      .click();
    await page
      .locator("tr.env-manifest-row + tr label", { hasText: seededTest.name })
      .click();
    await expect(
      page
        .locator("tr.env-manifest-row")
        .first()
        .getByRole("button", { name: /Tests & Panels \(1\)/ }),
    ).toBeVisible();

    const saved = page.waitForResponse(
      (response) =>
        response.request().method() === "POST" &&
        response.url().includes("/rest/SamplePatientEntry"),
    );
    await page.getByRole("button", { name: "Save", exact: true }).click();
    await saved;
    await expect(page.getByText(`Order ${labNo} saved`).first()).toBeVisible({
      timeout: NAV_TIMEOUT,
    });

    await page.goto(`/order/environmental/enter?order=${labNo}`, {
      waitUntil: "domcontentloaded",
    });
    await expect(sampleType).toHaveValue(SAMPLE_TYPE, { timeout: NAV_TIMEOUT });
    await expect(container).toHaveValue(longestContainer);
    await expect(sampleSite).toHaveValue(String(site.id));
    await expect(page.locator("#locationDetails-0")).toHaveValue("Inlet");
    await expectShownWhole(page, "sampleType-0");
    await expectShownWhole(page, "container-0");
    await expectShownWhole(page, "sample-site-0");
  });
});
