import { randomUUID } from "node:crypto";
import { expect, test } from "../../../helpers/test-base";
import {
  API,
  createProfile,
  numeric,
  publish,
  send,
  type Draft,
} from "../../../helpers/analyzer-profile-api";

/**
 * OGC-1793: the analyzer type catalog lists only the latest revision of each
 * type. An analyzer that has not adopted a newer revision yet keeps its own,
 * so the Analyzers list names its type by that revision's own name with the
 * revision waiting for it, and Edit setup shows the analyzer's revision, read
 * only, and saves without moving it. A newer revision that was deactivated
 * cannot be adopted, so neither place offers it.
 */
test.describe("An analyzer on an older revision of its type", () => {
  test("is named in the list and keeps its revision through Edit setup", async ({
    page,
  }) => {
    const run = randomUUID().slice(0, 8);
    const typeName = `Older revision ${run}`;
    const analyzerName = `Older revision bench ${run}`;

    const first = await createProfile(page, typeName, [
      numeric("OLDREV-1", "94500-6"),
    ]);
    const profileId = first.profile.profileMeta.id;
    const units = (await (
      await page.request.get(`${API}/test-catalog/lab-units`)
    ).json()) as Array<{ id: string | number }>;
    const analyzer = await send(page, "post", "/analyzer/analyzers", {
      name: analyzerName,
      profileId,
      profileRevision: 1,
      testUnitIds: [String(units[0].id)],
    });
    const second: Draft = await send(
      page,
      "post",
      `/analyzer-types/${encodeURIComponent(profileId)}/update`,
      { sourceRevision: 1 },
    );
    await publish(
      page,
      {
        ...second,
        profile: {
          ...second.profile,
          profileMeta: {
            ...second.profile.profileMeta,
            displayName: `${typeName} v2`,
          },
        },
      },
      [numeric("OLDREV-1", "94500-6"), numeric("OLDREV-2", "94309-2")],
    );

    await page.goto(`/analyzers?search=${encodeURIComponent(analyzerName)}`, {
      waitUntil: "domcontentloaded",
    });
    await expect(page.getByTestId(`analyzer-type-${analyzer.id}`)).toHaveText(
      `${typeName} (revision 1, revision 2 available)`,
      { timeout: 60_000 },
    );

    await page.goto(`/analyzers?setup=instrument&analyzerId=${analyzer.id}`, {
      waitUntil: "domcontentloaded",
    });
    const typePicker = page.getByRole("combobox", { name: "Analyzer type" });
    await expect(typePicker).toHaveValue(
      new RegExp(`^${typeName} · .* · revision 1$`),
      { timeout: 60_000 },
    );
    await expect(typePicker).toHaveJSProperty("readOnly", true);
    await expect(
      page.getByText(
        `This analyzer uses revision 1 of ${typeName}. Revision 2 is available: adopt it from Analyzer Types.`,
      ),
    ).toBeVisible();
    await expect(
      page.getByRole("link", { name: "Analyzer not listed?" }),
    ).toHaveCount(0);

    const renamed = `${analyzerName} B`;
    await page.getByRole("textbox", { name: "Analyzer name" }).fill(renamed);
    const saved = page.waitForResponse(
      (response) =>
        response.url().endsWith(`/rest/analyzer/analyzers/${analyzer.id}`) &&
        response.request().method() === "PUT",
    );
    await page.getByRole("button", { name: "Continue to Connect" }).click();
    expect((await saved).status()).toBe(200);
    await expect(page).toHaveURL(/setup=connect/);
    await expect(page.getByText("Select an analyzer type")).toHaveCount(0);

    const stored = await (
      await page.request.get(`${API}/analyzer/analyzers/${analyzer.id}`)
    ).json();
    const record = stored.analyzers?.[0] ?? stored;
    expect(record.name).toBe(renamed);
    expect(record.profileRevision).toBe(1);
  });

  test("is not offered a newer revision that was deactivated", async ({
    page,
  }) => {
    const run = randomUUID().slice(0, 8);
    const typeName = `Deactivated revision ${run}`;
    const analyzerName = `Deactivated revision bench ${run}`;

    const first = await createProfile(page, typeName, [
      numeric("DEACREV-1", "94500-6"),
    ]);
    const profileId = first.profile.profileMeta.id;
    const units = (await (
      await page.request.get(`${API}/test-catalog/lab-units`)
    ).json()) as Array<{ id: string | number }>;
    const analyzer = await send(page, "post", "/analyzer/analyzers", {
      name: analyzerName,
      profileId,
      profileRevision: 1,
      testUnitIds: [String(units[0].id)],
    });
    const second: Draft = await send(
      page,
      "post",
      `/analyzer-types/${encodeURIComponent(profileId)}/update`,
      { sourceRevision: 1 },
    );
    await publish(page, second, [numeric("DEACREV-1", "94500-6")]);
    await send(
      page,
      "post",
      `/analyzer-types/${encodeURIComponent(profileId)}/deactivate`,
      {},
    );

    await page.goto(`/analyzers?search=${encodeURIComponent(analyzerName)}`, {
      waitUntil: "domcontentloaded",
    });
    await expect(page.getByTestId(`analyzer-type-${analyzer.id}`)).toHaveText(
      `${typeName} (revision 1)`,
      { timeout: 60_000 },
    );

    await page.goto(`/analyzers?setup=instrument&analyzerId=${analyzer.id}`, {
      waitUntil: "domcontentloaded",
    });
    await expect(
      page.getByRole("combobox", { name: "Analyzer type" }),
    ).toHaveValue(new RegExp(`^${typeName} · .* · revision 1$`), {
      timeout: 60_000,
    });
    await expect(page.getByText(/is available: adopt it/)).toHaveCount(0);
  });
});
