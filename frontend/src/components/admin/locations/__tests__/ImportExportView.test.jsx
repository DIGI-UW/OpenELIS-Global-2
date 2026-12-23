import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import messages from "../../../../languages/en.json";

/**
 * OGC-1363 section F: files are staged with their area, the preview shows the
 * counts, the decision queue and the Replace deactivations, Apply stays
 * disabled until every decision is made, and Replace asks for an explicit
 * acknowledgement of the deactivations.
 */
const { utils, api, notify } = vi.hoisted(() => ({
  utils: { postToOpenElisServerFormDataJsonResponse: vi.fn() },
  api: { getJson: vi.fn() },
  notify: vi.fn(),
}));

vi.mock("../../../utils/Utils", () => utils);
vi.mock("../locationsApi", () => api);

import ImportExportView from "../ImportExportView";
import { LocationsContext } from "../LocationsPage";

const PLAN = {
  importRunId: "run-1",
  mode: "replace",
  scope: {
    text: "This file has dept rows. Referral labs will not change.",
    types: ["dept"],
    untouched: [],
    wardParents: ["PMGH"],
  },
  counts: {
    new: 1,
    updated: 1,
    unchanged: 0,
    reactivated: 0,
    deactivated: 1,
    decision: 1,
    rejected: 0,
  },
  rows: [
    {
      file: "organizations-png.csv",
      line: 2,
      outcome: "updated",
      type: "dept",
      code: "PMGH-OPD",
      name: "Outpatient Department",
      diffs: [{ field: "contactName", oldValue: "A", newValue: "B" }],
      candidates: [],
      pair: null,
      registry: false,
    },
    {
      file: "organizations-png.csv",
      line: 3,
      outcome: "new",
      type: "dept",
      code: "PMGH-EYE",
      name: "Eye Clinic",
      diffs: [],
      candidates: [],
      pair: null,
      registry: false,
    },
    {
      file: "organizations-png.csv",
      line: 4,
      outcome: "decision",
      type: "dept",
      code: "",
      name: "Outpatient Department",
      diffs: [],
      candidates: [
        {
          id: "c1",
          name: "Outpatient Department",
          code: "",
          parent: "Gerehu",
          active: true,
          inUse: 14,
        },
      ],
      pair: null,
      registry: false,
    },
  ],
  deactivations: [
    {
      id: "u4",
      name: "Medical Ward 3",
      code: "",
      location: "PMGH",
      inUse: { open: 0, total: 410 },
    },
  ],
  unresolvedCount: 0,
  errors: [],
};

const wrap = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <LocationsContext.Provider
        value={{ lists: null, reloadLists: vi.fn(), notify, go: vi.fn() }}
      >
        <MemoryRouter initialEntries={["/MasterListsPage/locations/import"]}>
          <ImportExportView />
        </MemoryRouter>
      </LocationsContext.Provider>
    </IntlProvider>,
  );

describe("ImportExportView (OGC-1363)", () => {
  beforeEach(() => {
    utils.postToOpenElisServerFormDataJsonResponse.mockReset();
    api.getJson.mockReset();
    api.getJson.mockResolvedValue([]);
    notify.mockReset();
  });

  it("stages a file with the area inferred from its name, previews, and gates Apply on the decisions", async () => {
    utils.postToOpenElisServerFormDataJsonResponse.mockImplementation(
      (path, data, cb) => cb(PLAN),
    );
    wrap();
    const input = document.querySelector('input[type="file"]');
    const file = new File(["type,name\n"], "organizations-png.csv", {
      type: "text/csv",
    });
    fireEvent.change(input, { target: { files: [file] } });
    expect(
      await screen.findByTestId("locations-import-file"),
    ).toHaveTextContent("organizations-png.csv");
    expect(screen.getByLabelText("Area")).toHaveValue("organizations");

    fireEvent.click(screen.getByRole("radio", { name: /^Replace/ }));
    fireEvent.click(screen.getByTestId("locations-import-preview"));
    expect(
      await screen.findByTestId("locations-import-count-new"),
    ).toHaveTextContent("1");
    expect(
      screen.getByTestId("locations-import-count-deactivated"),
    ).toHaveTextContent("1");
    const [path, data] =
      utils.postToOpenElisServerFormDataJsonResponse.mock.calls[0];
    expect(path).toBe("/rest/locations/import/preview");
    expect(data.get("mode")).toBe("replace");
    expect(data.get("areas")).toBe("organizations");
    expect(screen.getByText("Medical Ward 3 (PMGH)")).toBeInTheDocument();
    expect(screen.getByText(/This file has dept rows/)).toBeInTheDocument();

    const apply = screen.getByTestId("locations-import-apply");
    expect(apply).toBeDisabled();
    fireEvent.click(
      screen.getByLabelText(/Use this record: Outpatient Department/),
    );
    expect(apply).toBeEnabled();
    fireEvent.click(apply);
    expect(await screen.findByText("Apply this import?")).toBeInTheDocument();
    const confirm = screen.getAllByRole("button", { name: "Apply" }).pop();
    expect(confirm).toBeDisabled();
    fireEvent.click(
      screen.getByLabelText("I understand 1 records will be deactivated"),
    );
    expect(confirm).toBeEnabled();
    fireEvent.click(confirm);
    await waitFor(() =>
      expect(
        utils.postToOpenElisServerFormDataJsonResponse,
      ).toHaveBeenCalledTimes(2),
    );
    const [applyPath, applyData] =
      utils.postToOpenElisServerFormDataJsonResponse.mock.calls[1];
    expect(applyPath).toBe("/rest/locations/import/apply");
    expect(JSON.parse(applyData.get("decisions"))).toEqual({
      4: { choice: "use:c1", remember: false },
    });
    expect(
      await screen.findByTestId("locations-import-done"),
    ).toBeInTheDocument();
  });

  it("shows the rows that load without their supervising facility, with the reason and the count (OGC-1753)", async () => {
    utils.postToOpenElisServerFormDataJsonResponse.mockImplementation(
      (path, data, cb) =>
        cb({
          ...PLAN,
          mode: "merge",
          counts: { new: 1, supervisingFacilitySkipped: 1 },
          rows: [
            {
              file: "organizations-png.csv",
              line: 2,
              outcome: "new",
              type: "referring clinic",
              code: "LAE-BAP",
              name: "Butibam Aid Post",
              diffs: [],
              candidates: [],
              pair: null,
              registry: false,
              warnings: [
                "supervising facility 'Nowhere Health Centre' not found, so the facility loads without it",
              ],
            },
          ],
          deactivations: [],
        }),
    );
    wrap();
    const input = document.querySelector('input[type="file"]');
    fireEvent.change(input, {
      target: {
        files: [
          new File(["type,name\n"], "organizations-png.csv", {
            type: "text/csv",
          }),
        ],
      },
    });
    await screen.findByTestId("locations-import-file");
    fireEvent.click(screen.getByTestId("locations-import-preview"));
    expect(
      await screen.findByTestId("locations-import-row-warning"),
    ).toHaveTextContent(
      "supervising facility 'Nowhere Health Centre' not found, so the facility loads without it",
    );
    expect(
      screen.getByTestId("locations-import-supervising-skipped"),
    ).toHaveTextContent(
      "Rows that load without their supervising facility: 1. Each says why.",
    );
    expect(screen.getByTestId("locations-import-count-new")).toHaveTextContent(
      "1",
    );
    fireEvent.click(screen.getByTestId("locations-import-apply"));
    expect(await screen.findByText("Apply this import?")).toBeInTheDocument();
    expect(
      screen.getByTestId("locations-import-confirm-supervising-skipped"),
    ).toHaveTextContent(
      "Rows that load without their supervising facility: 1. Each says why.",
    );
  });

  it("names an updated row's changes by the form's labels (OGC-1753)", async () => {
    utils.postToOpenElisServerFormDataJsonResponse.mockImplementation(
      (path, data, cb) =>
        cb({
          ...PLAN,
          mode: "merge",
          counts: { updated: 1 },
          rows: [
            {
              file: "organizations-png.csv",
              line: 2,
              outcome: "updated",
              type: "referring clinic",
              code: "LAE-BAP",
              name: "Butibam Aid Post",
              diffs: [
                {
                  field: "supervisingFacility",
                  oldValue: null,
                  newValue: "Walk Health Centre",
                },
                {
                  field: "category",
                  oldValue: "Health centre",
                  newValue: "District hospital",
                },
                { field: "identifier:MFL", oldValue: "", newValue: "18" },
                { field: "active", oldValue: "N", newValue: "Y" },
              ],
              candidates: [],
              pair: null,
              registry: false,
            },
          ],
          deactivations: [],
        }),
    );
    wrap();
    const input = document.querySelector('input[type="file"]');
    fireEvent.change(input, {
      target: {
        files: [
          new File(["type,name\n"], "organizations-png.csv", {
            type: "text/csv",
          }),
        ],
      },
    });
    await screen.findByTestId("locations-import-file");
    fireEvent.click(screen.getByTestId("locations-import-preview"));
    expect(
      await screen.findByText(
        "Supervising facility: (empty) → Walk Health Centre; Category: Health centre → District hospital; MFL: (empty) → 18; Active: No → Yes",
      ),
    ).toBeInTheDocument();
  });

  it("reports a preview the server refused", async () => {
    utils.postToOpenElisServerFormDataJsonResponse.mockImplementation(
      (path, data, cb) =>
        cb({ status: 422, error: "'wrong' is not an import area" }),
    );
    wrap();
    const input = document.querySelector('input[type="file"]');
    fireEvent.change(input, {
      target: {
        files: [new File(["x"], "organizations-bad.csv", { type: "text/csv" })],
      },
    });
    await screen.findByTestId("locations-import-file");
    fireEvent.click(screen.getByTestId("locations-import-preview"));
    expect(
      await screen.findByText(/'wrong' is not an import area/),
    ).toBeInTheDocument();
  });
  const previewWith = async (plan) => {
    utils.postToOpenElisServerFormDataJsonResponse.mockImplementation(
      (path, data, cb) => cb(plan),
    );
    wrap();
    const input = document.querySelector('input[type="file"]');
    fireEvent.change(input, {
      target: {
        files: [
          new File(["type,name\n"], "organizations-png.csv", {
            type: "text/csv",
          }),
        ],
      },
    });
    await screen.findByTestId("locations-import-file");
    fireEvent.click(screen.getByTestId("locations-import-preview"));
    await screen.findByTestId("locations-import-count-new");
  };

  it("shows a file's own errors and the columns it ignored (OGC-1420 1d)", async () => {
    await previewWith({
      ...PLAN,
      errors: ["organizations-png.csv: the file is empty"],
      ignoredColumns: ["Notes", "Region"],
    });
    expect(screen.getByTestId("locations-import-file-error")).toHaveTextContent(
      "organizations-png.csv: the file is empty",
    );
    expect(screen.getByTestId("locations-import-ignored")).toHaveTextContent(
      "These columns are not imported and were ignored: Notes, Region",
    );
  });

  it("names each recent run's files and tells a preview from an apply (OGC-1420 9b)", async () => {
    api.getJson.mockResolvedValue([
      {
        id: "r2",
        startedAt: "2026-10-02 10:00",
        user: "admin",
        mode: "merge",
        summary: '{"new":2,"updated":1}',
        files: ["organizations-png.csv"],
        action: "apply",
      },
      {
        id: "r1",
        startedAt: "2026-10-02 09:55",
        user: "admin",
        mode: "merge",
        summary: '{"new":2}',
        files: ["organizations-draft.csv"],
        action: "preview",
      },
    ]);
    wrap();
    const applied = await screen.findByTestId("locations-import-run-r2");
    expect(applied).toHaveTextContent("Applied");
    expect(applied).toHaveTextContent("organizations-png.csv");
    expect(applied).toHaveTextContent("2 New, 1 Updated");
    expect(screen.getByTestId("locations-import-run-r1")).toHaveTextContent(
      "Preview",
    );
  });

  it("restates in the confirmation what Apply does with each answered rename and decision, and names the skipped rows (OGC-1805)", async () => {
    const decision = PLAN.rows[2];
    const plan = {
      ...PLAN,
      mode: "merge",
      deactivations: [],
      counts: {
        new: 1,
        updated: 1,
        unchanged: 0,
        reactivated: 0,
        deactivated: 0,
        decision: 3,
        rejected: 0,
        rename: 2,
      },
      rows: [
        PLAN.rows[0],
        PLAN.rows[1],
        { ...decision, line: 4 },
        { ...decision, line: 5 },
        { ...decision, line: 6 },
        {
          ...PLAN.rows[1],
          line: 7,
          outcome: "rename",
          name: "Eye Clinik",
          pair: { id: "p1", name: "Eye Clinic" },
        },
        {
          ...PLAN.rows[1],
          line: 8,
          outcome: "rename",
          name: "Ear Clinic",
          pair: { id: "p2", name: "Eat Clinic" },
        },
      ],
    };
    const applied = {
      ...plan,
      counts: {
        new: 3,
        updated: 2,
        unchanged: 1,
        reactivated: 0,
        deactivated: 0,
        decision: 0,
        rejected: 0,
        skipped: 1,
      },
      rows: [],
    };
    utils.postToOpenElisServerFormDataJsonResponse.mockImplementation(
      (path, data, cb) => cb(path.endsWith("/apply") ? applied : plan),
    );
    api.getJson.mockResolvedValue([
      {
        id: "r3",
        startedAt: "2026-12-20 11:22",
        user: "admin",
        mode: "merge",
        summary: '{"new":3,"updated":2,"unchanged":1,"skipped":1}',
        files: ["organizations-png.csv"],
        action: "apply",
      },
    ]);
    wrap();
    fireEvent.change(document.querySelector('input[type="file"]'), {
      target: {
        files: [
          new File(["type,name\n"], "organizations-png.csv", {
            type: "text/csv",
          }),
        ],
      },
    });
    await screen.findByTestId("locations-import-file");
    fireEvent.click(screen.getByTestId("locations-import-preview"));
    await screen.findByTestId("locations-import-count-new");
    [
      "decision-4-new",
      "decision-5-skip",
      "decision-6-c1",
      "rename-7-same",
      "rename-8-different",
    ].forEach((id) => fireEvent.click(document.getElementById(id)));
    fireEvent.click(screen.getByTestId("locations-import-apply"));
    expect(await screen.findByText("Apply this import?")).toBeInTheDocument();

    expect(screen.getByText("3 New")).toBeInTheDocument();
    expect(screen.getByText("2 Updated")).toBeInTheDocument();
    expect(
      screen.getByText("Matched to the record you chose: 1"),
    ).toBeInTheDocument();
    expect(screen.getByText("1 Skipped")).toBeInTheDocument();

    fireEvent.click(screen.getAllByRole("button", { name: "Apply" }).pop());
    expect(
      await screen.findByTestId("locations-import-done"),
    ).toHaveTextContent(
      "3 New, 2 Updated, 1 Unchanged, 0 Reactivated, 0 Deactivated, 0 Needs decision, 0 Rejected, 1 Skipped.",
    );
    expect(screen.getByTestId("locations-import-run-r3")).toHaveTextContent(
      "3 New, 2 Updated, 1 Unchanged, 1 Skipped",
    );
  });

  describe("a run the proxy stopped waiting for (OGC-1805)", () => {
    const EARLIER = {
      id: "r1",
      startedAt: "2026-12-20 08:00",
      user: "admin",
      mode: "merge",
      summary: '{"new":2}',
      files: ["organizations-png.csv"],
      action: "preview",
    };
    const finished = (action) => ({
      id: "r9",
      startedAt: "2026-12-20 09:00",
      user: "admin",
      mode: "merge",
      summary: '{"new":4090}',
      files: ["organizations-png.csv"],
      action,
    });

    beforeEach(() => {
      vi.useFakeTimers({ shouldAdvanceTime: true });
    });

    afterEach(() => {
      vi.useRealTimers();
    });

    const stageFile = async () => {
      wrap();
      const input = document.querySelector('input[type="file"]');
      fireEvent.change(input, {
        target: {
          files: [
            new File(["type,name\n"], "organizations-png.csv", {
              type: "text/csv",
            }),
          ],
        },
      });
      await screen.findByTestId("locations-import-file");
    };

    it("says the server is still previewing, not that the file cannot be read, and shows the run when it lands", async () => {
      api.getJson.mockResolvedValue([EARLIER]);
      utils.postToOpenElisServerFormDataJsonResponse.mockImplementation(
        (path, data, cb) => cb({ status: 504, error: "Gateway Time-out" }),
      );
      await stageFile();
      await screen.findByTestId("locations-import-run-r1");

      fireEvent.click(screen.getByTestId("locations-import-preview"));

      expect(
        await screen.findByTestId("locations-import-still-working"),
      ).toHaveTextContent(
        "The server is still previewing this file. It appears under Recent imports when it finishes.",
      );
      expect(
        screen.queryByText(/The import could not be read/),
      ).not.toBeInTheDocument();
      expect(screen.getByTestId("locations-import-preview")).toBeDisabled();

      api.getJson.mockResolvedValue([finished("preview"), EARLIER]);
      await vi.advanceTimersByTimeAsync(10000);

      expect(
        await screen.findByTestId("locations-import-finished-late"),
      ).toHaveTextContent(
        "The preview finished: 4090 New. Download its report under Recent imports.",
      );
      expect(screen.getByTestId("locations-import-run-r9")).toBeInTheDocument();
      expect(
        screen.queryByTestId("locations-import-still-working"),
      ).not.toBeInTheDocument();
      expect(screen.getByTestId("locations-import-preview")).toBeEnabled();
    });

    it("tells the user not to apply again while the server is still applying, and names the outcome when it lands", async () => {
      api.getJson.mockResolvedValue([EARLIER]);
      utils.postToOpenElisServerFormDataJsonResponse.mockImplementation(
        (path, data, cb) =>
          path.endsWith("/preview")
            ? cb({ ...PLAN, mode: "merge", deactivations: [] })
            : cb({ status: 504, error: "Gateway Time-out" }),
      );
      await stageFile();
      fireEvent.click(screen.getByTestId("locations-import-preview"));
      fireEvent.click(
        await screen.findByLabelText(/Use this record: Outpatient Department/),
      );
      fireEvent.click(screen.getByTestId("locations-import-apply"));
      fireEvent.click(screen.getAllByRole("button", { name: "Apply" }).pop());

      expect(
        await screen.findByTestId("locations-import-still-working"),
      ).toHaveTextContent(
        "The server is still applying this file. Do not apply it again: it appears under Recent imports when it finishes.",
      );
      expect(screen.getByTestId("locations-import-apply")).toBeDisabled();
      expect(notify).not.toHaveBeenCalled();

      api.getJson.mockResolvedValue([finished("apply"), EARLIER]);
      await vi.advanceTimersByTimeAsync(10000);

      expect(
        await screen.findByTestId("locations-import-finished-late"),
      ).toHaveTextContent(
        "The import finished: 4090 New. Download its report under Recent imports.",
      );
      expect(
        screen.queryByTestId("locations-import-apply"),
      ).not.toBeInTheDocument();
    });

    it("names a late run that found nothing to add or change by its counts, not by an empty list", async () => {
      api.getJson.mockResolvedValue([EARLIER]);
      utils.postToOpenElisServerFormDataJsonResponse.mockImplementation(
        (path, data, cb) => cb({ status: 504, error: "Gateway Time-out" }),
      );
      await stageFile();
      await screen.findByTestId("locations-import-run-r1");
      fireEvent.click(screen.getByTestId("locations-import-preview"));
      await screen.findByTestId("locations-import-still-working");

      api.getJson.mockResolvedValue([
        { ...finished("preview"), summary: '{"new":0,"updated":0}' },
        EARLIER,
      ]);
      await vi.advanceTimersByTimeAsync(10000);

      expect(
        await screen.findByTestId("locations-import-finished-late"),
      ).toHaveTextContent(
        "The preview finished: 0 New. Download its report under Recent imports.",
      );
    });

    it("waits for its own run, not an earlier preview of the same file made on this page", async () => {
      const earlierPreview = {
        ...finished("preview"),
        id: "r5",
        summary: '{"new":1,"updated":1}',
      };
      let recentNow = [EARLIER];
      api.getJson.mockImplementation(() => Promise.resolve(recentNow));
      let posts = 0;
      utils.postToOpenElisServerFormDataJsonResponse.mockImplementation(
        (path, data, cb) => {
          posts += 1;
          if (posts === 1) {
            recentNow = [earlierPreview, EARLIER];
            cb({ ...PLAN, mode: "merge", deactivations: [] });
          } else {
            cb({ status: 504, error: "Gateway Time-out" });
          }
        },
      );
      await stageFile();
      fireEvent.click(screen.getByTestId("locations-import-preview"));
      fireEvent.click(
        await screen.findByRole("button", { name: "← Back to List" }),
      );
      await vi.advanceTimersByTimeAsync(0);
      fireEvent.click(screen.getByTestId("locations-import-preview"));
      await screen.findByTestId("locations-import-still-working");

      await vi.advanceTimersByTimeAsync(10000);

      expect(
        screen.queryByTestId("locations-import-finished-late"),
      ).not.toBeInTheDocument();
      expect(
        screen.getByTestId("locations-import-still-working"),
      ).toBeInTheDocument();
      expect(screen.getByTestId("locations-import-preview")).toBeDisabled();

      recentNow = [finished("preview"), earlierPreview, EARLIER];
      await vi.advanceTimersByTimeAsync(10000);

      expect(
        await screen.findByTestId("locations-import-finished-late"),
      ).toHaveTextContent(
        "The preview finished: 4090 New. Download its report under Recent imports.",
      );
    });

    it("does not take a run of the same file in the other mode for its own", async () => {
      api.getJson.mockResolvedValue([EARLIER]);
      utils.postToOpenElisServerFormDataJsonResponse.mockImplementation(
        (path, data, cb) => cb({ status: 504, error: "Gateway Time-out" }),
      );
      await stageFile();
      await screen.findByTestId("locations-import-run-r1");
      fireEvent.click(screen.getByTestId("locations-import-preview"));
      await screen.findByTestId("locations-import-still-working");

      api.getJson.mockResolvedValue([
        { ...finished("preview"), id: "r8", mode: "replace" },
        EARLIER,
      ]);
      await vi.advanceTimersByTimeAsync(10000);

      expect(
        screen.queryByTestId("locations-import-finished-late"),
      ).not.toBeInTheDocument();
      expect(
        screen.getByTestId("locations-import-still-working"),
      ).toBeInTheDocument();
    });

    it("says a late run that failed on the server ended with errors, and marks it failed under Recent imports", async () => {
      api.getJson.mockResolvedValue([EARLIER]);
      utils.postToOpenElisServerFormDataJsonResponse.mockImplementation(
        (path, data, cb) =>
          path.endsWith("/preview")
            ? cb({ ...PLAN, mode: "merge", deactivations: [] })
            : cb({ status: 504, error: "Gateway Time-out" }),
      );
      await stageFile();
      fireEvent.click(screen.getByTestId("locations-import-preview"));
      fireEvent.click(
        await screen.findByLabelText(/Use this record: Outpatient Department/),
      );
      fireEvent.click(screen.getByTestId("locations-import-apply"));
      fireEvent.click(screen.getAllByRole("button", { name: "Apply" }).pop());
      await screen.findByTestId("locations-import-still-working");

      api.getJson.mockResolvedValue([
        {
          ...finished("apply"),
          summary: '{"new":12}',
          status: "FAILED",
        },
        EARLIER,
      ]);
      await vi.advanceTimersByTimeAsync(10000);

      expect(
        await screen.findByTestId("locations-import-failed-late"),
      ).toHaveTextContent(
        "The import ended with errors: 12 New. Download its report under Recent imports to see what was not saved.",
      );
      expect(
        screen.queryByTestId("locations-import-finished-late"),
      ).not.toBeInTheDocument();
      expect(screen.getByTestId("locations-import-run-r9")).toHaveTextContent(
        "Failed",
      );
      expect(
        screen.getByTestId("locations-import-run-r1"),
      ).not.toHaveTextContent("Failed");
    });
  });
});
