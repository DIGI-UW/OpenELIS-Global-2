import { expect, Locator, Page } from "@playwright/test";

const escapeRegExp = (value: string) =>
  value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");

export class AnalyzerSetupPage {
  readonly page: Page;
  readonly surface: Locator;
  readonly nameInput: Locator;
  readonly typePicker: Locator;
  readonly labUnitPicker: Locator;
  readonly senderIdInput: Locator;
  /** The heading of the step the setup is on. */
  readonly currentStep: Locator;
  readonly importDirectoryInput: Locator;

  constructor(page: Page) {
    this.page = page;
    this.surface = page.locator('[data-testid="analyzer-setup"]');
    this.nameInput = page.getByRole("textbox", { name: "Analyzer name" });
    this.typePicker = page.getByRole("combobox", { name: "Analyzer type" });
    this.labUnitPicker = page.getByRole("combobox", { name: /^Lab units/ });
    this.currentStep = this.surface
      .locator('[data-testid^="analyzer-setup-step-"]')
      .getByRole("heading", { level: 2 });
    this.senderIdInput = page.getByRole("textbox", {
      name: "Analyzer system name",
      exact: true,
    });
    this.importDirectoryInput = page.getByRole("textbox", {
      name: "Directory",
      exact: true,
    });
  }

  async expectOpen() {
    await expect(this.surface).toBeVisible();
    await expect(
      this.surface.getByRole("heading", {
        level: 1,
        name: "Set up a new analyzer",
      }),
    ).toBeVisible();
  }

  async fillName(name: string) {
    await this.nameInput.click();
    await expect(this.nameInput).toBeFocused();
    await this.nameInput.press("ControlOrMeta+A");
    await this.nameInput.pressSequentially(name);
    await expect(this.nameInput).toHaveValue(name);
  }

  /** With a pin, the option for exactly that revision; each revision is its own option. */
  profileOption(profileName: string, pin?: { revision: number }) {
    const option =
      escapeRegExp(profileName) + (pin ? `.*revision ${pin.revision}$` : "");
    return this.page
      .getByRole("option", { name: new RegExp(option, "i") })
      .first();
  }

  async selectProfile(
    profileName: string,
    pin?: { profileId: string; revision: number },
  ) {
    await this.typePicker.click();
    await this.typePicker.fill(profileName);
    await this.profileOption(profileName, pin).click();
    await expect(this.page).toHaveURL((url) =>
      pin
        ? url.searchParams.get("profile") === pin.profileId &&
          url.searchParams.get("revision") === String(pin.revision)
        : Boolean(url.searchParams.get("profile")) &&
          Boolean(url.searchParams.get("revision")),
    );
    await expect(this.typePicker).toHaveValue(
      new RegExp(escapeRegExp(profileName), "i"),
    );
    await expect(this.nameInput).toBeEditable();
  }

  async selectFirstLabUnit() {
    await this.labUnitPicker.click();
    const option = this.page.locator('[role="option"]:visible').first();
    await expect(option).toBeVisible();
    await option.click();
    await this.nameInput.click();
    await expect(option).not.toBeVisible();
  }

  labUnitOption(name: string) {
    return this.page
      .locator('[role="option"]:visible')
      .filter({ hasText: name })
      .first();
  }

  async selectLabUnit(name: string) {
    await this.labUnitPicker.click();
    await this.labUnitPicker.fill(name);
    const option = this.labUnitOption(name);
    await expect(option).toBeVisible();
    await option.click();
    await this.nameInput.click();
    await expect(option).not.toBeVisible();
  }

  async continueToAssays() {
    await this.page.getByRole("button", { name: "Continue to Assays" }).click();
    await expect(this.page).toHaveURL(
      (url) =>
        url.searchParams.get("setup") === "assays" &&
        Boolean(url.searchParams.get("analyzerId")),
    );
  }

  /**
   * From the saved Connect step, through Assays as the defaults left them, to
   * Verify: less the assays named in `assaysOff`. `atAssays` runs on the
   * Assays step before anything there changes.
   */
  async continueToVerify({
    assaysOff = [],
    atAssays,
  }: { assaysOff?: string[]; atAssays?: () => Promise<void> } = {}) {
    await this.continueToAssays();
    await atAssays?.();
    for (const code of assaysOff) {
      const assay = this.page.getByTestId(`analyzer-assay-${code}`);
      await assay.locator("label").first().click();
      await expect(assay.getByRole("checkbox")).not.toBeChecked();
    }
    await this.page.getByRole("button", { name: "Continue to Verify" }).click();
    await expect(this.page).toHaveURL(
      (url) =>
        url.searchParams.get("setup") === "verify" &&
        Boolean(url.searchParams.get("analyzerId")),
    );
  }

  async continueToConnect() {
    const button = this.page.getByRole("button", {
      name: "Continue to Connect",
    });
    await expect(button).toBeEnabled();
    await button.click();
    await expect(this.page).toHaveURL(
      (url) => url.searchParams.get("setup") === "connect",
    );
  }

  async fillNetworkAddress(address: string) {
    await this.page
      .getByRole("textbox", {
        name: /Analyzer (?:source )?address/,
      })
      .fill(address);
  }

  async fillSenderId(senderId: string) {
    await this.senderIdInput.fill(senderId);
  }

  async fillPort(port: string) {
    const input = this.surface.getByRole("spinbutton", { name: /port/i });
    if (await input.isVisible()) {
      await input.click();
      await input.press("ControlOrMeta+A");
      await input.pressSequentially(port);
      await input.press("Tab");
      await expect(input).toHaveValue(port);
    }
  }

  async fillImportDirectory(path: string) {
    await this.importDirectoryInput.fill(path);
  }

  async testConnection() {
    await this.page
      .getByRole("button", { name: "Test connection", exact: true })
      .click();
    await expect(
      this.page.getByRole("heading", { name: "Connection evidence" }),
    ).toBeVisible();
    await expect(this.page.getByText("Connection ready")).toBeVisible();
  }

  async close() {
    await this.page
      .getByRole("button", { name: "Close analyzer setup" })
      .click();
    await expect(this.surface).not.toBeVisible();
  }
}
