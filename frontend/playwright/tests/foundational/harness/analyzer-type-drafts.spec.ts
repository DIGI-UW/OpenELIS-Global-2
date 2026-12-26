import { randomUUID } from "node:crypto";
import { expect, test } from "../../../helpers/test-base";
import { openAnalyzerTypes } from "../../../helpers/analyzer-types-page";

test.describe("Analyzer type drafts (OGC-5490)", () => {
  test("lists a started draft, edits it, and discarding another frees its name", async ({
    page,
  }) => {
    const runId = randomUUID().slice(0, 8);
    const kept = `Drafts kept ${runId}`;
    const discarded = `Drafts discarded ${runId}`;

    const startDraft = async (name: string) => {
      await openAnalyzerTypes(page);
      await page
        .getByRole("button", { name: "Create type", exact: true })
        .click();
      const dialog = page.getByRole("dialog", { name: "Create type" });
      await dialog.getByRole("textbox", { name: "Type name" }).fill(name);
      await dialog
        .getByRole("button", { name: "Create type", exact: true })
        .click();
      const draftPage = page.getByTestId("analyzer-type-draft-page");
      await expect(
        draftPage.getByRole("heading", {
          level: 1,
          name: `New type: ${name}`,
        }),
      ).toBeVisible();
    };

    await startDraft(kept);
    await startDraft(discarded);

    await openAnalyzerTypes(page);
    await page.getByRole("button", { name: "Drafts", exact: true }).click();
    await expect(page).toHaveURL(/view=drafts/);
    const drafts = page.getByTestId("analyzer-type-drafts");
    await drafts.getByRole("searchbox", { name: "Search drafts" }).fill(runId);
    await expect(
      drafts.getByRole("row", { name: new RegExp(kept) }),
    ).toContainText("In progress");

    // Edit opens the draft's page; Finish later comes back to the drafts.
    await drafts.getByRole("button", { name: `Edit ${kept}` }).click();
    await expect(
      page
        .getByTestId("analyzer-type-draft-page")
        .getByRole("heading", { level: 1, name: `New type: ${kept}` }),
    ).toBeVisible();
    await page
      .getByTestId("analyzer-type-draft-page")
      .getByRole("button", { name: "Finish later", exact: true })
      .click();
    await expect(page).toHaveURL(/view=drafts/);

    // Cancel keeps the draft; confirming discards it.
    await drafts.getByRole("button", { name: `Discard ${discarded}` }).click();
    await page
      .getByRole("dialog")
      .getByRole("button", { name: "Cancel", exact: true })
      .click();
    await expect(
      drafts.getByRole("row", { name: new RegExp(discarded) }),
    ).toBeVisible();

    await drafts.getByRole("button", { name: `Discard ${discarded}` }).click();
    await page
      .getByRole("dialog")
      .getByRole("button", { name: /discard draft/i })
      .click();
    await expect(
      drafts.getByRole("row", { name: new RegExp(discarded) }),
    ).toHaveCount(0);
    await expect(
      drafts.getByRole("row", { name: new RegExp(kept) }),
    ).toBeVisible();

    // The freed name can be used again.
    await startDraft(discarded);
  });
});
