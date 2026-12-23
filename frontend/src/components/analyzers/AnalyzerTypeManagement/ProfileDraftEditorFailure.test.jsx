import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { vi } from "vitest";
import "@testing-library/jest-dom";
import messages from "../../../languages/en.json";
import {
  getAnalyzerTypeDraft,
  getAnalyzerTypeTemplate,
  updateAnalyzerTypeDraft,
  getAnalyzerTypeControlRecognition,
  updateAnalyzerTypeControlRecognition,
  publishAnalyzerTypeDraft,
} from "../../../services/analyzerService";
import ProfileDraftEditor from "./ProfileDraftEditor";
import fileProfile from "../../../../../tools/openelis-analyzer-bridge/contracts/analyzer/v1/fixtures/analyzer-profile-file.json";
import astmProfile from "../../../../../tools/openelis-analyzer-bridge/contracts/analyzer/v1/fixtures/analyzer-profile-astm.json";

vi.mock("../../../services/analyzerService", () => ({
  publishAnalyzerTypeDraft: vi.fn(),
  getAnalyzerTypeDraft: vi.fn(),
  getAnalyzerTypeTemplate: vi.fn(),
  updateAnalyzerTypeDraft: vi.fn(),
  getAnalyzerTypeControlRecognition: vi.fn(),
  updateAnalyzerTypeControlRecognition: vi.fn(),
}));

// Role queries are slow on the full editor, as in the other editor tests.
vi.setConfig({ testTimeout: 15000 });
const clone = (value) => JSON.parse(JSON.stringify(value));
let stored;
const recognition = () => ({
  draftId: stored.draftId,
  validationIssues: stored.validationIssues,
  recognition: {
    mode: "RULES",
    affirmedNoControlResults: false,
    conditions: [],
    availableSources: [],
  },
});
const mount = (profile = fileProfile) => {
  stored = {
    draftId: "draft-failure",
    kind: "DUPLICATE",
    profile: clone(profile),
    validationIssues: [],
  };
  delete stored.profile.catalog;
  return render(
    <IntlProvider locale="en" messages={messages}>
      <ProfileDraftEditor draft={clone(stored)} onStateChange={vi.fn()} />
    </IntlProvider>,
  );
};
const edit = async (name, value) => {
  const input = screen.getByRole("textbox", { name });
  const user = userEvent.setup();
  await user.clear(input);
  await user.paste(value);
};
const save = () =>
  userEvent.click(
    screen.getByRole("button", { name: "Save and validate settings" }),
  );

beforeEach(() => {
  vi.clearAllMocks();
  getAnalyzerTypeDraft.mockImplementation((id, callback) =>
    callback(clone(stored)),
  );
  getAnalyzerTypeControlRecognition.mockImplementation((id, callback) =>
    callback(recognition()),
  );
  updateAnalyzerTypeControlRecognition.mockReset();
  publishAnalyzerTypeDraft.mockReset();
  getAnalyzerTypeTemplate.mockReset();
});

describe("keyboard recovery after a failed save", () => {
  it("moves focus to the error when saving a FILE draft fails", async () => {
    mount();
    updateAnalyzerTypeDraft.mockImplementation((id, profile, callback) =>
      callback({ error: "Bridge refused the profile" }),
    );
    await edit("Filename pattern", "*.csv");
    await save();
    const alert = (
      await screen.findByText("Bridge refused the profile")
    ).closest('[role="alert"]');
    expect(alert).toHaveFocus();
  });

  it("moves focus to the error when saving an ASTM draft fails", async () => {
    mount(astmProfile);
    updateAnalyzerTypeDraft.mockImplementation((id, profile, callback) =>
      callback({ error: "Bridge refused the profile" }),
    );
    await edit("Analyzer identifier pattern", "RENAMED-.*");
    await save();
    const alert = (
      await screen.findByText("Bridge refused the profile")
    ).closest('[role="alert"]');
    expect(alert).toHaveFocus();
  });

  it("moves focus to Reload when the draft changed since it was opened", async () => {
    mount();
    getAnalyzerTypeDraft.mockImplementation((id, callback) =>
      callback({
        ...clone(stored),
        profile: {
          ...clone(stored.profile),
          configDefaults: {
            ...clone(stored.profile.configDefaults),
            filePattern: "*.changed",
          },
        },
      }),
    );
    await edit("Filename pattern", "*.csv");
    await save();
    const reload = await screen.findByRole("button", {
      name: "Reload saved draft and discard local edits",
    });
    expect(reload).toHaveFocus();
    expect(updateAnalyzerTypeDraft).not.toHaveBeenCalled();
  });

  it("moves focus back to Reload when reloading fails twice with the same message", async () => {
    mount();
    getAnalyzerTypeDraft
      .mockImplementationOnce((id, callback) =>
        callback({
          ...clone(stored),
          profile: {
            ...clone(stored.profile),
            configDefaults: {
              ...clone(stored.profile.configDefaults),
              filePattern: "*.changed",
            },
          },
        }),
      )
      .mockImplementation((id, callback) =>
        // Asynchronous, like the real request: a synchronous callback would
        // batch both state updates and hide the repeated message.
        setTimeout(() => callback({ error: "Bridge is unreachable" }), 0),
      );
    await edit("Filename pattern", "*.csv");
    await save();
    const reload = await screen.findByRole("button", {
      name: "Reload saved draft and discard local edits",
    });
    fireEvent.click(reload);
    await screen.findByText("Bridge is unreachable");
    await waitFor(() => expect(reload).toHaveFocus());
    reload.blur();
    fireEvent.click(reload);
    await waitFor(() => expect(reload).toHaveFocus());
  });

  it("returns focus to the editor after the draft is reloaded", async () => {
    mount();
    getAnalyzerTypeDraft.mockImplementationOnce((id, callback) =>
      callback({
        ...clone(stored),
        profile: {
          ...clone(stored.profile),
          configDefaults: {
            ...clone(stored.profile.configDefaults),
            filePattern: "*.changed",
          },
        },
      }),
    );
    await edit("Filename pattern", "*.csv");
    await save();
    await userEvent.click(
      await screen.findByRole("button", {
        name: "Reload saved draft and discard local edits",
      }),
    );
    expect(
      screen.queryByRole("button", {
        name: "Reload saved draft and discard local edits",
      }),
    ).not.toBeInTheDocument();
    expect(
      screen.getByText("Type settings", { selector: "legend" }),
    ).toHaveFocus();
  });

  it("leaves focus alone after control recognition is saved", async () => {
    mount();
    updateAnalyzerTypeControlRecognition.mockImplementation(
      (id, update, callback) =>
        callback({
          ...recognition(),
          recognition: {
            mode: "NONE",
            affirmedNoControlResults: true,
            conditions: [],
            availableSources: [],
          },
        }),
    );
    await userEvent.click(
      await screen.findByText(
        "This interface does not transmit control results",
      ),
    );
    await userEvent.click(
      screen.getByText(
        "I confirm this interface does not transmit control results",
      ),
    );
    await userEvent.click(
      screen.getByRole("button", { name: "Save control recognition" }),
    );
    await waitFor(() =>
      expect(updateAnalyzerTypeControlRecognition).toHaveBeenCalled(),
    );
    expect(
      screen.getByText("Type settings", { selector: "legend" }),
    ).not.toHaveFocus();
  });

  it("does not make the whole editor a focus stop when plain text is clicked", async () => {
    mount();
    const region = screen.getByRole("region", { name: "Type settings" });
    await userEvent.click(
      screen.getByText("Type settings", { selector: "legend" }),
    );
    expect(region).not.toHaveFocus();
    expect(region).not.toHaveAttribute("tabindex");
  });

  it("lists each Bridge validation issue on its own line", async () => {
    mount();
    updateAnalyzerTypeDraft.mockImplementation((id, profile, callback) => {
      stored = {
        ...stored,
        profile,
        validationIssues: [
          "Filename pattern does not match .xlsx",
          "Directory is required",
        ],
      };
      callback(clone(stored));
    });
    await edit("Filename pattern", "*.csv");
    await save();
    const warning = (
      await screen.findByText("The type needs attention")
    ).closest(".cds--inline-notification");
    const items = within(warning).getAllByRole("listitem");
    expect(items.map((item) => item.textContent)).toEqual([
      "Filename pattern does not match .xlsx",
      "Directory is required",
    ]);
  });
});
