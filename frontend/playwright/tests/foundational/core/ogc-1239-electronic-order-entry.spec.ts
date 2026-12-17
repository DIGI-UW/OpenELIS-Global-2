import { test, expect, Page } from "../../../helpers/test-base";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";
import { csrfToken } from "../../../helpers/api-session";
import { letters, seedPatient } from "../../../helpers/seed-patient-order";
import { isSettingOn, setSetting } from "../../../fixtures/esig-admin";

/**
 * OGC-1239: the retired Add Order screen is gone. An electronic order (one a
 * referring system sent, listed under Incoming Orders) opens in the order
 * flow's Enter step, filled in and never saved without the user, and every
 * old address still lands there.
 *
 * The referring system is stood in for by answering the order lookup
 * (LabOrderSearchProvider) in its real JSON shape, built from this lab's own
 * catalogue and a patient seeded through the app.
 */

const API = "/api/OpenELIS-Global/rest";
const EXTERNAL_ORDERS = "external orders";

type Named = { id: string; name: string };

interface Catalogue {
  typeA: Named;
  typeB: Named;
  /** A test offered on both sample types, so the order cannot say which. */
  shared: Named;
  /** A test offered on sample type A. */
  onA: Named;
}

const isOrderLookup = (url: URL) =>
  url.pathname.endsWith("/ajaxQueryXML") &&
  url.searchParams.get("provider") === "LabOrderSearchProvider";

/** A test this lab offers on two sample types, found through the order form's own endpoints. */
async function catalogue(page: Page): Promise<Catalogue> {
  const types = (await (
    await page.request.get(`${API}/user-sample-types`)
  ).json()) as { id: string; value: string }[];
  const offeredOn = new Map<string, { name: string; types: Named[] }>();
  const firstTest = new Map<string, Named>();
  for (const type of types) {
    const answer = (await (
      await page.request.get(`${API}/sample-type-tests?sampleType=${type.id}`)
    ).json()) as { tests?: { id: string; name: string }[] };
    for (const offered of answer.tests ?? []) {
      const id = String(offered.id);
      if (!firstTest.has(String(type.id))) {
        firstTest.set(String(type.id), { id, name: offered.name });
      }
      const entry = offeredOn.get(id) ?? { name: offered.name, types: [] };
      entry.types.push({ id: String(type.id), name: type.value });
      offeredOn.set(id, entry);
      if (entry.types.length === 2) {
        const [typeA, typeB] = entry.types;
        return {
          typeA,
          typeB,
          shared: { id, name: entry.name },
          onA: firstTest.get(typeA.id)!,
        };
      }
    }
  }
  throw new Error("no test is offered on two sample types");
}

/** The order lookup's answer for an order naming a patient, a requester new to the lab, a sample and a test without its sample type. */
function orderLookupAnswer(
  patientGuid: string,
  requesterLastName: string,
  { typeA, typeB, shared, onA }: Catalogue,
) {
  return {
    fieldmessage: {
      message: "valid",
      formfield: {
        order: {
          requester: {
            firstName: "Grace",
            lastName: requesterLastName,
            phone: "+256700000001",
          },
          requestingOrg: "",
          location: "",
          patient: { guid: patientGuid },
          sampleTypes: {
            sampleType: {
              id: Number(typeA.id),
              name: typeA.name,
              panels: "",
              tests: { test: { id: Number(onA.id), name: onA.name } },
              collection: "",
            },
          },
          crosspanels: "",
          crosstests: {
            crosstest: {
              name: shared.name,
              crosssampletypes: {
                crosssampletype: [
                  {
                    name: typeA.name,
                    testid: Number(shared.id),
                    id: Number(typeA.id),
                  },
                  {
                    name: typeB.name,
                    testid: Number(shared.id),
                    id: Number(typeB.id),
                  },
                ],
              },
            },
          },
        },
      },
    },
  };
}

async function generatedLabNumber(page: Page): Promise<string> {
  const answer = await page.request.get(
    `${API}/SampleEntryGenerateScanProvider`,
    { headers: { "X-CSRF-Token": await csrfToken(page) } },
  );
  const labNo = ((await answer.json()) as { body?: string }).body ?? "";
  expect(labNo, "a lab number was generated").not.toBe("");
  return labNo;
}

test.describe("OGC-1239 old order entry addresses", () => {
  test("a link to the retired Add Order screen opens the electronic order on Enter Order, never auto-saved", async ({
    page,
  }) => {
    await page.goto(
      "/SamplePatientEntry?ID=QA1239-LINK&labNumber=DEV01269999999999999&attemptAutoSave=true",
      { waitUntil: "domcontentloaded" },
    );
    await expect(page).toHaveURL(
      /\/order\/clinical\/enter\?externalOrder=QA1239-LINK&labNo=DEV01269999999999999$/,
      { timeout: NAV_TIMEOUT },
    );
  });

  test("an EQA receipt link opens Enter Order with the sample marked EQA", async ({
    page,
  }) => {
    await page.goto("/SamplePatientEntry?isEQA=true&cycleId=0", {
      waitUntil: "domcontentloaded",
    });
    await expect(page).toHaveURL(
      /\/order\/clinical\/enter\?eqa=true&cycleId=0$/,
      { timeout: NAV_TIMEOUT },
    );
    await expect(page.locator("#isEQASample")).toBeChecked({
      timeout: NAV_TIMEOUT,
    });
  });

  test("the bare address opens a blank Enter Order", async ({ page }) => {
    await page.goto("/SamplePatientEntry", { waitUntil: "domcontentloaded" });
    await expect(page).toHaveURL(/\/order\/clinical\/enter$/, {
      timeout: NAV_TIMEOUT,
    });
    await expect(page.locator("#labNumber")).not.toHaveValue("", {
      timeout: NAV_TIMEOUT,
    });
  });
});

test.describe("OGC-1239 a step opened on the order its address names", () => {
  test("shows the order loading rather than a blank form, then says an order not on file could not be loaded", async ({
    page,
  }) => {
    const labNumber = "QA1239-NO-SUCH-ORDER";
    let releaseSearch: (() => void) | undefined;
    const searchHeld = new Promise<void>((resolve) => {
      releaseSearch = resolve;
    });
    await page.route(
      (url) => url.pathname.endsWith("/rest/order/search"),
      async (route) => {
        await searchHeld;
        await route.continue();
      },
    );

    await page.goto(`/order/clinical/collect?order=${labNumber}`, {
      waitUntil: "domcontentloaded",
    });
    await expect(page.getByText(`Loading order ${labNumber}...`)).toBeVisible({
      timeout: NAV_TIMEOUT,
    });
    await expect(page.getByText("No tests to collect")).toHaveCount(0);

    releaseSearch?.();
    await expect(page.getByText("Failed to load order")).toBeVisible({
      timeout: NAV_TIMEOUT,
    });
    await expect(page.getByText(labNumber, { exact: true })).toBeVisible();
    await expect(page.getByText(`Loading order ${labNumber}...`)).toHaveCount(
      0,
    );
    await expect(page.getByText("No tests to collect")).toBeVisible({
      timeout: UI_TIMEOUT,
    });
  });
});

test.describe("OGC-1239 electronic orders on Enter Order", () => {
  test.describe.configure({ mode: "serial" });

  let acceptedBefore: boolean;

  test.beforeAll(async ({ browser }) => {
    const context = await browser.newContext({
      storageState: "playwright/.auth/user.json",
    });
    const page = await context.newPage();
    acceptedBefore = await isSettingOn(page, EXTERNAL_ORDERS);
    await context.close();
  });

  test.afterAll(async ({ browser }) => {
    const context = await browser.newContext({
      storageState: "playwright/.auth/user.json",
    });
    const page = await context.newPage();
    await setSetting(page, EXTERNAL_ORDERS, acceptedBefore);
    await context.close();
  });

  test("a lab that does not accept external orders says so and opens an empty order", async ({
    page,
  }) => {
    await setSetting(page, EXTERNAL_ORDERS, false);
    let lookups = 0;
    await page.route(isOrderLookup, (route) => {
      lookups += 1;
      return route.abort();
    });

    await page.goto("/order/clinical/enter?externalOrder=QA1239-OFF", {
      waitUntil: "domcontentloaded",
    });

    await expect(page.getByTestId("external-order-disabled")).toBeVisible({
      timeout: NAV_TIMEOUT,
    });
    await expect(page.locator("#labNumber")).not.toHaveValue("", {
      timeout: NAV_TIMEOUT,
    });
    expect(lookups, "the order is not read").toBe(0);
  });

  test("an electronic order fills in Enter Order and waits for the user", async ({
    page,
  }) => {
    await setSetting(page, EXTERNAL_ORDERS, true);
    const offered = await catalogue(page);
    const patient = await seedPatient(page);
    const details = (await (
      await page.request.get(
        `${API}/patient-details?patientID=${patient.patientPK}`,
      )
    ).json()) as { guid: string };
    const requesterLastName = `Okello${letters(5)}`;
    const labNo = await generatedLabNumber(page);
    await page.route(isOrderLookup, (route) =>
      route.fulfill({
        contentType: "application/json",
        body: JSON.stringify(
          orderLookupAnswer(details.guid, requesterLastName, offered),
        ),
      }),
    );
    const saves: string[] = [];
    page.on("request", (request) => {
      if (
        request.method() === "POST" &&
        request.url().includes("/SamplePatientEntry")
      ) {
        saves.push(request.url());
      }
    });

    await page.goto(
      `/order/clinical/enter?externalOrder=QA1239-FILL&labNo=${labNo}`,
      { waitUntil: "domcontentloaded" },
    );

    await expect(page.getByTestId("external-order-loaded")).toBeVisible({
      timeout: NAV_TIMEOUT,
    });
    await expect(page.locator("#labNumber")).toHaveValue(labNo);
    await expect(page.getByTestId("order-context-card")).toContainText(
      new RegExp(patient.lastName, "i"),
      { timeout: UI_TIMEOUT },
    );
    await expect(page.locator("#providerFirstName")).toHaveValue("Grace");
    await expect(page.locator("#providerLastName")).toHaveValue(
      requesterLastName,
    );
    await expect(page.locator(`#test-0-${offered.onA.id}`)).toBeChecked({
      timeout: UI_TIMEOUT,
    });

    const awaiting = page.getByTestId("external-order-awaiting");
    await expect(awaiting).toContainText(offered.shared.name);
    await page.locator("#awaitingSpecimen-0").click();
    await page.getByRole("option", { name: offered.typeB.name }).click();
    await expect(page.locator(`#test-1-${offered.shared.id}`)).toBeChecked({
      timeout: UI_TIMEOUT,
    });

    expect(saves, "nothing is saved without the user").toEqual([]);
  });

  test("an electronic order keeps its banner and the tests waiting for a sample type through the next tab and back", async ({
    page,
  }) => {
    await setSetting(page, EXTERNAL_ORDERS, true);
    const offered = await catalogue(page);
    const patient = await seedPatient(page);
    const details = (await (
      await page.request.get(
        `${API}/patient-details?patientID=${patient.patientPK}`,
      )
    ).json()) as { guid: string };
    const requesterLastName = `Okello${letters(5)}`;
    const labNo = await generatedLabNumber(page);
    await page.route(isOrderLookup, (route) =>
      route.fulfill({
        contentType: "application/json",
        body: JSON.stringify(
          orderLookupAnswer(details.guid, requesterLastName, offered),
        ),
      }),
    );
    const stepper = page.locator(".order-stepper");

    await page.goto(
      `/order/clinical/enter?externalOrder=QA1239-TRIP&labNo=${labNo}`,
      { waitUntil: "domcontentloaded" },
    );
    await expect(page.getByTestId("external-order-awaiting")).toContainText(
      offered.shared.name,
      { timeout: NAV_TIMEOUT },
    );

    await stepper
      .getByRole("button", { name: /^Prepare Samples/ })
      .first()
      .click();
    await expect(page).toHaveURL(/\/order\/clinical\/collect/, {
      timeout: NAV_TIMEOUT,
    });
    await stepper
      .getByRole("button", { name: /^Enter Order/ })
      .first()
      .click();
    await expect(page).toHaveURL(/\/order\/clinical\/enter/, {
      timeout: NAV_TIMEOUT,
    });

    await expect(page.getByTestId("external-order-loaded")).toBeVisible({
      timeout: NAV_TIMEOUT,
    });
    await expect(page.getByTestId("external-order-awaiting")).toContainText(
      offered.shared.name,
    );
    await expect(page.locator("#labNumber")).toHaveValue(labNo);
    await expect(page.locator("#providerLastName")).toHaveValue(
      requesterLastName,
    );
    await page.locator("#awaitingSpecimen-0").click();
    await page.getByRole("option", { name: offered.typeB.name }).click();
    await expect(page.locator(`#test-1-${offered.shared.id}`)).toBeChecked({
      timeout: UI_TIMEOUT,
    });
  });

  test("Incoming Orders opens an order's Enter and Edit in the order flow", async ({
    page,
  }) => {
    await setSetting(page, EXTERNAL_ORDERS, true);
    const externalOrderId = `QA1239-IN${letters(4)}`;
    await page.route(
      (url) =>
        url.pathname.endsWith("/rest/ElectronicOrders") &&
        url.searchParams.get("searchType") === "IDENTIFIER",
      (route) =>
        route.fulfill({
          contentType: "application/json",
          body: JSON.stringify({
            eOrders: [
              {
                electronicOrderId: "9123901",
                externalOrderId,
                requestDateDisplay: "12/08/2026",
                patientLastName: "Okwir",
                patientFirstName: "Amina",
                status: "Entered",
                testName: "Hemoglobin",
                labNo: "",
              },
            ],
          }),
        }),
    );
    await page.context().route(isOrderLookup, (route) =>
      route.fulfill({
        contentType: "application/json",
        body: JSON.stringify({
          fieldmessage: { message: "order not found", formfield: "" },
        }),
      }),
    );

    await page.goto("/ElectronicOrders", { waitUntil: "domcontentloaded" });
    await page.locator("#searchValue").fill(externalOrderId);
    await page.locator("#searchValue").press("Enter");
    const row = page.locator("tr.cds--parent-row", {
      hasText: "Okwir",
    });
    await expect(row).toBeVisible({ timeout: NAV_TIMEOUT });
    await row.locator("button").first().click();
    const expanded = page.locator('tr[data-child-row="true"]');
    await expect(expanded).toBeVisible({ timeout: UI_TIMEOUT });

    for (const action of ["Enter Order", "Edit Order"]) {
      const [opened] = await Promise.all([
        page.context().waitForEvent("page"),
        expanded.getByRole("button", { name: action }).click(),
      ]);
      await expect(opened).toHaveURL(
        new RegExp(`/order/clinical/enter\\?externalOrder=${externalOrderId}$`),
        { timeout: NAV_TIMEOUT },
      );
      await expect(opened.getByTestId("external-order-failed")).toBeVisible({
        timeout: NAV_TIMEOUT,
      });
      await opened.close();
    }
  });

  test("Incoming Orders ends its wait and says so when a search fails", async ({
    page,
  }) => {
    await page.route(
      (url) =>
        url.pathname.endsWith("/rest/ElectronicOrders") &&
        url.searchParams.get("searchType") === "IDENTIFIER",
      (route) =>
        route.fulfill({
          status: 500,
          contentType: "application/json",
          body: JSON.stringify({ status: 500, error: "Internal Server Error" }),
        }),
    );

    await page.goto("/ElectronicOrders", { waitUntil: "domcontentloaded" });
    await page.locator("#searchValue").fill(`QA1239-FAIL${letters(4)}`);
    await page.locator("#searchValue").press("Enter");

    await expect(
      page.getByText("The search could not be completed.", { exact: false }),
    ).toBeVisible({ timeout: NAV_TIMEOUT });
    await expect(page.getByTitle("Loading orders...")).toBeHidden();
    await expect(page.getByText("No Electronic Orders")).toBeHidden();
  });
});
