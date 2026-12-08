import { test, expect, type Page } from "../../../helpers/test-base";
import { LONG_TIMEOUT, NAV_TIMEOUT } from "../../../helpers/timeouts";
import { createProgramOrder } from "../../../helpers/program-order";
import { letters } from "../../../helpers/seed-patient-order";

/**
 * OGC-1239: Modify Order shows an order's program questions with the stored
 * answers and lets the user change them, but saving never stored a change:
 * the page said "Successfully saved" and the order kept the answers Enter
 * Order had stored. A multi-select also showed none of its stored choices,
 * and the next pick there replaced them all with that one pick; once it did
 * keep them, its open list sorted itself again after each pick, so a quick
 * second click could land on another choice.
 *
 * The order is placed under Cytology, whose questionnaire the foundational
 * fixtures load; the questions are the first single choice and the first
 * multi-select it asks.
 */

const API = "/api/OpenELIS-Global/rest";

interface AnswerOption {
  valueString?: string;
  valueCoding?: { code: string; display?: string };
}

interface QuestionnaireItem {
  linkId: string;
  text?: string;
  type?: string;
  repeats?: boolean;
  answerOption?: AnswerOption[];
}

interface ChoiceQuestion {
  label: string;
  options: string[];
}

const optionLabel = (option: AnswerOption) =>
  option.valueString ?? option.valueCoding?.display ?? "";

const escaped = (text: string) => text.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");

async function choiceQuestion(
  page: Page,
  programId: string,
  multiSelect: boolean,
): Promise<ChoiceQuestion> {
  const questionnaire = (await (
    await page.request.get(`${API}/program/${programId}/questionnaire`)
  ).json()) as { item?: QuestionnaireItem[] };
  const question = (questionnaire.item ?? []).find(
    (item) =>
      item.type === "choice" &&
      (item.repeats === true) === multiSelect &&
      item.text &&
      (item.answerOption ?? []).length >= 2,
  );
  if (!question) {
    throw new Error(
      `Cytology asks no ${multiSelect ? "multi-select" : "single-choice"} question with two options`,
    );
  }
  return {
    label: question.text as string,
    options: (question.answerOption as AnswerOption[]).map(optionLabel),
  };
}

async function openModifyOrder(page: Page, labNo: string) {
  await page.goto(`/ModifyOrder?accessionNumber=${encodeURIComponent(labNo)}`, {
    waitUntil: "domcontentloaded",
  });
}

async function saveModifiedOrder(page: Page) {
  await page.getByRole("button", { name: "Next", exact: true }).click();
  await page.getByRole("button", { name: "Next", exact: true }).click();
  const saved = page.waitForResponse(
    (response) =>
      response.url().includes("/rest/SampleEdit") &&
      response.request().method() === "POST",
    { timeout: LONG_TIMEOUT },
  );
  await page.getByRole("button", { name: "Submit", exact: true }).click();
  expect((await saved).status()).toBe(200);
  await expect(page.getByText("Successfully saved")).toBeVisible({
    timeout: NAV_TIMEOUT,
  });
}

const multiSelect = (page: Page, label: string) =>
  page.getByRole("combobox", { name: new RegExp(`^${escaped(label)}`) });

const choiceList = (page: Page, label: string) =>
  page.getByRole("listbox", { name: new RegExp(`^${escaped(label)}`) });

async function pickInMultiSelect(page: Page, label: string, option: string) {
  await multiSelect(page, label).click();
  await choiceList(page, label)
    .getByRole("option", { name: option, exact: true })
    .click();
  await page.keyboard.press("Escape");
}

const chosenCount = (count: number) =>
  new RegExp(`Total items selected: ${count}\\.`);

test.describe("Modify Order: program answers (OGC-1239)", () => {
  test("an answer changed in Modify Order is the one the order holds afterwards", async ({
    page,
  }) => {
    test.setTimeout(180_000);
    const order = await createProgramOrder(page, {
      program: "Cytology",
      sampleType: "Fluid",
      patient: { firstName: `Answer${letters(5)}`, lastName: letters(8) },
    });
    const { label, options } = await choiceQuestion(
      page,
      order.programId,
      false,
    );
    const answer = options[1];

    await test.step("change the answer and save the order", async () => {
      await openModifyOrder(page, order.labNo);
      const question = page.getByLabel(label, { exact: true });
      await expect(question).toBeVisible({ timeout: NAV_TIMEOUT });
      await question.selectOption({ label: answer });
      await saveModifiedOrder(page);
    });

    await test.step("Modify Order opened again shows the changed answer", async () => {
      await openModifyOrder(page, order.labNo);
      const question = page.getByLabel(label, { exact: true });
      await expect(question.locator("option:checked")).toHaveText(answer, {
        timeout: NAV_TIMEOUT,
      });
    });
  });

  test("a multi-select shows its stored choices and a new pick adds to them", async ({
    page,
  }) => {
    test.setTimeout(240_000);
    const order = await createProgramOrder(page, {
      program: "Cytology",
      sampleType: "Fluid",
      patient: { firstName: `Choices${letters(5)}`, lastName: letters(8) },
    });
    const { label, options } = await choiceQuestion(
      page,
      order.programId,
      true,
    );

    await test.step("pick a first choice and save the order", async () => {
      await openModifyOrder(page, order.labNo);
      await expect(multiSelect(page, label)).toBeVisible({
        timeout: NAV_TIMEOUT,
      });
      await pickInMultiSelect(page, label, options[0]);
      await expect(multiSelect(page, label)).toHaveAccessibleName(
        chosenCount(1),
      );
      await saveModifiedOrder(page);
    });

    await test.step("opened again, it shows that choice; a second pick keeps it and the open list keeps its order", async () => {
      await openModifyOrder(page, order.labNo);
      await expect(multiSelect(page, label)).toHaveAccessibleName(
        chosenCount(1),
        { timeout: NAV_TIMEOUT },
      );
      await multiSelect(page, label).click();
      const shown = choiceList(page, label).getByRole("option");
      await expect(shown.first()).toHaveText(options[0]);
      const opened = await shown.allInnerTexts();
      await choiceList(page, label)
        .getByRole("option", { name: options[1], exact: true })
        .click();
      await expect(multiSelect(page, label)).toHaveAccessibleName(
        chosenCount(2),
      );
      await expect(shown).toHaveText(opened);
      await page.keyboard.press("Escape");
      await saveModifiedOrder(page);
    });

    await test.step("opened again, it shows both choices", async () => {
      await openModifyOrder(page, order.labNo);
      await expect(multiSelect(page, label)).toHaveAccessibleName(
        chosenCount(2),
        { timeout: NAV_TIMEOUT },
      );
      await multiSelect(page, label).click();
      const choices = choiceList(page, label);
      for (const option of options.slice(0, 2)) {
        await expect(
          choices.getByRole("option", { name: option, exact: true }),
        ).toHaveAttribute("aria-selected", "true");
      }
    });

    await test.step("Enter Order opened on the order shows both choices, with nothing unsaved", async () => {
      await page.goto(
        `/order/clinical/enter?labNumber=${encodeURIComponent(order.labNo)}`,
        { waitUntil: "domcontentloaded" },
      );
      await expect(multiSelect(page, label)).toHaveAccessibleName(
        chosenCount(2),
        { timeout: NAV_TIMEOUT },
      );
      await expect(page.locator(".save-status-indicator")).toHaveText("Saved");
    });
  });
});
