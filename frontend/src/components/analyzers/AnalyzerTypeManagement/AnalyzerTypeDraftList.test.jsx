import React from "react";
import { render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";
import {
  deleteAnalyzerTypeDraft,
  listAnalyzerTypeDrafts,
} from "../../../services/analyzerService";
import AnalyzerTypeDraftList from "./AnalyzerTypeDraftList";

vi.mock("../../../services/analyzerService", () => ({
  deleteAnalyzerTypeDraft: vi.fn(),
  listAnalyzerTypeDrafts: vi.fn(),
}));

const draft = (n, overrides = {}) => ({
  draftId: `draft-${n}`,
  displayName: `Draft analyzer ${n}`,
  kind: "CREATE",
  updatedBy: "admin",
  updatedAt: "2026-12-01T10:00:00Z",
  ...overrides,
});

const renderList = (props = {}) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <AnalyzerTypeDraftList onEdit={vi.fn()} onError={vi.fn()} {...props} />
    </IntlProvider>,
  );

describe("AnalyzerTypeDraftList", () => {
  beforeEach(() => {
    vi.resetAllMocks();
  });

  it("lists each draft with its name, an In progress tag and who edited it", async () => {
    listAnalyzerTypeDrafts.mockImplementation((search, cb) =>
      cb([draft(1), draft(2)]),
    );
    renderList();

    const row = (await screen.findByText("Draft analyzer 1")).closest("tr");
    expect(within(row).getByText("In progress")).toBeInTheDocument();
    expect(within(row).getByText(/by admin/)).toBeInTheDocument();
    expect(screen.getByText("Draft analyzer 2")).toBeInTheDocument();
    expect(listAnalyzerTypeDrafts).toHaveBeenCalledWith(
      "",
      expect.any(Function),
      undefined,
    );
  });

  it("lists the drafts of the chosen Bridge", async () => {
    listAnalyzerTypeDrafts.mockImplementation((search, cb) => cb([]));
    renderList({ bridgeId: "2" });

    await waitFor(() =>
      expect(listAnalyzerTypeDrafts).toHaveBeenCalledWith(
        "",
        expect.any(Function),
        "2",
      ),
    );
  });

  it("opens the draft's page from Edit", async () => {
    listAnalyzerTypeDrafts.mockImplementation((search, cb) => cb([draft(1)]));
    const onEdit = vi.fn();
    renderList({ onEdit });

    await userEvent.click(
      await screen.findByRole("button", { name: "Edit Draft analyzer 1" }),
    );

    expect(onEdit).toHaveBeenCalledWith("draft-1");
  });

  it("searches by name", async () => {
    listAnalyzerTypeDrafts.mockImplementation((search, cb) =>
      cb(search ? [draft(7)] : [draft(1)]),
    );
    renderList();
    await screen.findByText("Draft analyzer 1");

    await userEvent.type(
      screen.getByRole("searchbox", { name: "Search drafts" }),
      "7",
    );

    expect(await screen.findByText("Draft analyzer 7")).toBeInTheDocument();
    expect(listAnalyzerTypeDrafts).toHaveBeenLastCalledWith(
      "7",
      expect.any(Function),
      undefined,
    );
  });

  it("shows an empty state when there are no drafts", async () => {
    listAnalyzerTypeDrafts.mockImplementation((search, cb) => cb([]));
    renderList();

    expect(await screen.findByText("No drafts in progress.")).toBeVisible();
  });

  it("shows a retryable error when the drafts cannot be loaded", async () => {
    listAnalyzerTypeDrafts
      .mockImplementationOnce((search, cb) => cb(undefined))
      .mockImplementation((search, cb) => cb([draft(1)]));
    renderList();

    expect(
      await screen.findByText("The drafts could not be loaded"),
    ).toBeVisible();
    await userEvent.click(screen.getByRole("button", { name: "Retry" }));

    expect(await screen.findByText("Draft analyzer 1")).toBeInTheDocument();
  });

  describe("discarding", () => {
    beforeEach(() => {
      listAnalyzerTypeDrafts.mockImplementation((search, cb) => cb([draft(1)]));
    });

    it("deletes nothing until the dialog is confirmed, and cancel keeps the draft", async () => {
      renderList();
      await userEvent.click(
        await screen.findByRole("button", {
          name: "Discard Draft analyzer 1",
        }),
      );

      expect(await screen.findByText("Discard this draft?")).toBeVisible();
      expect(deleteAnalyzerTypeDraft).not.toHaveBeenCalled();

      await userEvent.click(screen.getByRole("button", { name: "Cancel" }));

      expect(deleteAnalyzerTypeDraft).not.toHaveBeenCalled();
      expect(screen.getByText("Draft analyzer 1")).toBeInTheDocument();
    });

    it("deletes the draft on confirm and reloads the list", async () => {
      deleteAnalyzerTypeDraft.mockImplementation((id, cb) =>
        cb({ discarded: true }),
      );
      renderList();
      await userEvent.click(
        await screen.findByRole("button", {
          name: "Discard Draft analyzer 1",
        }),
      );
      listAnalyzerTypeDrafts.mockImplementation((search, cb) => cb([]));

      const dialog = await screen.findByRole("dialog");
      await userEvent.click(
        within(dialog).getByRole("button", { name: /discard draft/i }),
      );

      expect(deleteAnalyzerTypeDraft).toHaveBeenCalledWith(
        "draft-1",
        expect.any(Function),
        undefined,
      );
      expect(await screen.findByText("No drafts in progress.")).toBeVisible();
    });

    it("reports a failed discard, keeps the draft and closes the dialog", async () => {
      deleteAnalyzerTypeDraft.mockImplementation((id, cb) =>
        cb({ discarded: false, error: "Unknown draft", statusCode: 404 }),
      );
      const onError = vi.fn();
      renderList({ onError });
      await userEvent.click(
        await screen.findByRole("button", {
          name: "Discard Draft analyzer 1",
        }),
      );

      const dialog = await screen.findByRole("dialog");
      await userEvent.click(
        within(dialog).getByRole("button", { name: /discard draft/i }),
      );

      await waitFor(() =>
        expect(onError).toHaveBeenCalledWith("Unknown draft"),
      );
      expect(screen.getByText("Draft analyzer 1")).toBeInTheDocument();
    });
  });
});
