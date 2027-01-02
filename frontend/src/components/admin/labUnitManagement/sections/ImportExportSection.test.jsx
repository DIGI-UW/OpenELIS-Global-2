import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../../languages/en.json";
import {
  downloadBlob,
  postToOpenElisServerFormDataJsonResponse,
} from "../../../utils/Utils";
import ImportExportSection from "./ImportExportSection";

vi.mock("../../../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    downloadBlob: vi.fn(),
    postToOpenElisServerFormDataJsonResponse: vi.fn(),
  };
});

const PREVIEW_PLAN = {
  mode: "create_only",
  applied: false,
  counts: {
    new: 1,
    updated: 0,
    unchanged: 0,
    skipped: 0,
    rejected: 1,
    skippedTests: 1,
  },
  rows: [
    {
      line: 1,
      name: "Chemistry",
      domain: "CLINICAL",
      outcome: "new",
      existingId: null,
      reason: null,
      diffs: [],
      testsToAssign: ["Serum Glucose"],
      skippedTests: [{ name: "MissingTest", reason: "Test not found" }],
    },
    {
      line: 2,
      name: "BadUnit",
      domain: "BOTH",
      outcome: "rejected",
      existingId: null,
      reason:
        "Invalid domain 'BOTH'. Allowed values: CLINICAL, ENVIRONMENTAL, VECTOR",
      diffs: [],
      testsToAssign: [],
      skippedTests: [],
    },
  ],
  errors: [],
};

const renderSection = (onImportApplied = vi.fn()) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <ImportExportSection onImportApplied={onImportApplied} />
    </IntlProvider>,
  );

describe("LabUnitManagement ImportExportSection (OGC-189 M5b)", () => {
  const originalFetch = global.fetch;

  beforeEach(() => {
    vi.clearAllMocks();
    global.fetch = vi.fn().mockResolvedValue({
      ok: true,
      blob: () => Promise.resolve(new Blob(["{}"])),
    });
  });

  afterEach(() => {
    global.fetch = originalFetch;
  });

  test("exports lab units in selected format and scope", async () => {
    const user = userEvent.setup();
    renderSection();

    // Default is JSON + config
    await user.click(screen.getByRole("button", { name: /Download Export/i }));
    await waitFor(() =>
      expect(global.fetch).toHaveBeenCalledWith(
        expect.stringContaining(
          "/rest/lab-units-management/export?format=json&scope=config",
        ),
        expect.objectContaining({ credentials: "include" }),
      ),
    );
    expect(downloadBlob).toHaveBeenCalledWith(
      expect.any(Blob),
      "lab-units-config.json",
    );

    // Switch to CSV + with_tests
    await user.click(screen.getByLabelText("CSV"));
    await user.click(screen.getByLabelText("With assigned tests"));
    await user.click(screen.getByRole("button", { name: /Download Export/i }));
    await waitFor(() =>
      expect(global.fetch).toHaveBeenCalledWith(
        expect.stringContaining(
          "/rest/lab-units-management/export?format=csv&scope=with_tests",
        ),
        expect.objectContaining({ credentials: "include" }),
      ),
    );
    expect(downloadBlob).toHaveBeenCalledWith(
      expect.any(Blob),
      "lab-units-with_tests.csv",
    );
  });

  test("uploads file, previews rejected domain and skipped missing tests, then applies after confirmation", async () => {
    const user = userEvent.setup();
    const onImportApplied = vi.fn();

    postToOpenElisServerFormDataJsonResponse.mockImplementation(
      (path, formData, callback) => {
        if (path === "/rest/lab-units-management/import/preview") {
          expect(formData.get("mode")).toBe("create_only");
          callback(PREVIEW_PLAN);
        } else if (path === "/rest/lab-units-management/import/apply") {
          expect(formData.get("mode")).toBe("create_only");
          callback({ ...PREVIEW_PLAN, applied: true });
        }
      },
    );

    renderSection(onImportApplied);

    const previewButton = screen.getByRole("button", {
      name: /Preview Import/i,
    });
    expect(previewButton).toBeDisabled();

    // Select create_only mode and upload a JSON file
    await user.click(screen.getByLabelText(/Create only/i));
    const file = new File(['{"labUnits":[]}'], "lab-units.json", {
      type: "application/json",
    });
    const fileInput = document.querySelector('input[type="file"]');
    fireEvent.change(fileInput, { target: { files: [file] } });

    expect(await screen.findByText("lab-units.json")).toBeInTheDocument();
    expect(previewButton).toBeEnabled();

    await user.click(previewButton);

    // Preview stage shows nothing-saved notice, skipped tests warning, row outcomes, and rejection reason
    expect(
      await screen.findByText(
        messages["message.labUnit.importExport.nothingSaved"],
      ),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/1 test reference was not found/i),
    ).toBeInTheDocument();
    expect(screen.getByText("Chemistry")).toBeInTheDocument();
    expect(screen.getByText(/Serum Glucose/)).toBeInTheDocument();
    expect(screen.getByText(/MissingTest/)).toBeInTheDocument();
    expect(screen.getByText(/Invalid domain 'BOTH'/i)).toBeInTheDocument();

    // Open confirmation modal and apply
    await user.click(screen.getByRole("button", { name: /Apply Import/i }));
    expect(
      await screen.findByText(
        messages["label.labUnit.importExport.confirm.title"],
      ),
    ).toBeInTheDocument();

    // Confirm button inside modal
    const dialog = screen.getByRole("dialog");
    await user.click(
      within(dialog).getByRole("button", { name: /Apply Import/i }),
    );

    expect(
      await screen.findByText(
        messages["message.labUnit.importExport.complete"],
      ),
    ).toBeInTheDocument();
    expect(onImportApplied).toHaveBeenCalledTimes(1);
  });

  test("disables Apply Import when preview has only rejected rows", async () => {
    const user = userEvent.setup();
    postToOpenElisServerFormDataJsonResponse.mockImplementation(
      (_path, _formData, callback) => {
        callback({
          mode: "both",
          applied: false,
          counts: {
            new: 0,
            updated: 0,
            unchanged: 0,
            skipped: 0,
            rejected: 1,
            skippedTests: 0,
          },
          rows: [PREVIEW_PLAN.rows[1]],
          errors: [],
        });
      },
    );

    renderSection();
    const file = new File(['{"labUnits":[]}'], "bad.json", {
      type: "application/json",
    });
    fireEvent.change(document.querySelector('input[type="file"]'), {
      target: { files: [file] },
    });
    await user.click(screen.getByRole("button", { name: /Preview Import/i }));

    expect(
      await screen.findByText(/Invalid domain 'BOTH'/i),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: /Apply Import/i }),
    ).toBeDisabled();
  });
});
