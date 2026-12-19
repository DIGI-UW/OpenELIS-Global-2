import React from "react";
import { render, screen, fireEvent } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { vi } from "vitest";
import LabelPresetEditor from "./LabelPresetEditor";
import messages from "../../../languages/en.json";

// Mock the server utils
vi.mock("../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerFullResponse: vi.fn(),
  putToOpenElisServerFullResponse: vi.fn(),
}));

import {
  getFromOpenElisServer,
  postToOpenElisServerFullResponse,
  putToOpenElisServerFullResponse,
} from "../../utils/Utils";

const THIN_BARS = {
  code: "DEV01260000000000001.1",
  barWidthMm: 0.184,
  minimumBarWidthMm: 0.25,
  minimumWidthMm: 55,
  fits: false,
};

const CONTAINER_BARS = {
  code: "PLT-6f1c2a9e-3b7d-4c5a-8e2f-9d4b1a7c3e60-b2e8d5f1-7a4c-4e9b-a3d6-1c8f5e2b9a47",
  barWidthMm: 0.0375,
  minimumBarWidthMm: 0.25,
  fits: false,
};

const answerCode128Fit = (fit, containerFit = CONTAINER_BARS) =>
  getFromOpenElisServer.mockImplementation((url, callback) => {
    if (url.startsWith("/api/labelPresets/code128Fit")) {
      callback(fit);
    } else if (url.startsWith("/api/labelPresets/containerCode128Fit")) {
      callback(containerFit);
    }
  });

const code128FitCalls = () =>
  getFromOpenElisServer.mock.calls.filter(([url]) =>
    url.startsWith("/api/labelPresets/code128Fit"),
  );

const containerFitCalls = () =>
  getFromOpenElisServer.mock.calls.filter(([url]) =>
    url.startsWith("/api/labelPresets/containerCode128Fit"),
  );

const presetWith = (overrides) => ({
  id: 7,
  name: "QA Cryovial",
  barcodeType: "CODE_128",
  heightMm: 15,
  widthMm: 40,
  printsPerSample: true,
  printsPerOrder: false,
  defaultPerSample: 1,
  maxPerSample: 5,
  defaultPerOrder: 0,
  maxPerOrder: 10,
  isActive: true,
  isSystem: false,
  fields: [],
  ...overrides,
});

const renderEditor = (preset = null, onClose = vi.fn()) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <LabelPresetEditor preset={preset} onClose={onClose} />
    </IntlProvider>,
  );

describe("LabelPresetEditor", () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  // ── Modal lifecycle ──────────────────────────────────────────────────────

  test("renders Add title when no preset provided", () => {
    renderEditor();
    expect(
      screen.getByText(messages["admin.labelPresets.editor.titleAdd"]),
    ).toBeInTheDocument();
  });

  test("renders Edit title when preset provided", () => {
    renderEditor({
      id: 1,
      name: "test preset",
      barcodeType: "CODE_128",
      heightMm: 20,
      widthMm: 40,
      printsPerSample: true,
      printsPerOrder: false,
      defaultPerSample: 1,
      maxPerSample: 5,
      defaultPerOrder: 0,
      maxPerOrder: 10,
      isActive: true,
      isSystem: false,
      fields: [],
    });
    expect(
      screen.getByText(messages["admin.labelPresets.editor.titleEdit"]),
    ).toBeInTheDocument();
  });

  test("calls onClose with false when cancel clicked", () => {
    const onClose = vi.fn();
    renderEditor(null, onClose);
    fireEvent.click(screen.getByText(messages["label.button.cancel"]));
    expect(onClose).toHaveBeenCalledWith(false);
  });

  // ── Form validation ──────────────────────────────────────────────────────

  test("shows validation error for blank name on submit", async () => {
    renderEditor();

    // Clear the name field (it starts empty for Add)
    const nameInput = screen.getByLabelText(
      messages["admin.labelPresets.field.name"],
    );
    fireEvent.change(nameInput, { target: { value: "" } });

    fireEvent.click(screen.getByText(messages["label.button.save"]));

    await waitFor(() => {
      expect(
        screen.getByText(
          messages["admin.labelPresets.validation.name.required"],
        ),
      ).toBeInTheDocument();
    });
  });

  test("shows scope validation when both scope checkboxes unchecked", async () => {
    renderEditor();

    // Uncheck the default printsPerSample checkbox
    const sampleCheckbox = screen.getByLabelText(
      messages["admin.labelPresets.scope.sample"],
    );
    fireEvent.click(sampleCheckbox);

    // Fill in a name and other required fields to isolate scope error
    const nameInput = screen.getByLabelText(
      messages["admin.labelPresets.field.name"],
    );
    fireEvent.change(nameInput, { target: { value: "test preset" } });

    fireEvent.click(screen.getByText(messages["label.button.save"]));

    await waitFor(() => {
      expect(
        screen.getByText(
          messages["admin.labelPresets.validation.scope.required"],
        ),
      ).toBeInTheDocument();
    });
  });

  // ── Code 128 bar width hint (OGC-1445) ───────────────────────────────────

  test("warns when a Code 128 lab number prints bars too thin to scan on the label", async () => {
    answerCode128Fit(THIN_BARS);
    renderEditor(presetWith({}));

    const hint = await screen.findByTestId("label-barcode-width-hint");

    expect(code128FitCalls()[0][0]).toBe(
      "/api/labelPresets/code128Fit?widthMm=40&perSample=true",
    );
    expect(hint).toHaveTextContent("On a 40 mm label");
    expect(hint).toHaveTextContent("DEV01260000000000001.1");
    expect(hint).toHaveTextContent("bars 0.18 mm wide");
    expect(hint).toHaveTextContent("at least 0.25 mm");
    expect(hint).toHaveTextContent("at least 55 mm wide");
  });

  test("shows a bar just under the minimum as under it, not rounded up to it", async () => {
    answerCode128Fit({
      ...THIN_BARS,
      barWidthMm: 0.24698713,
      minimumWidthMm: 61,
    });
    renderEditor(presetWith({ widthMm: 60 }));

    const hint = await screen.findByTestId("label-barcode-width-hint");

    expect(hint).toHaveTextContent("On a 60 mm label");
    expect(hint).toHaveTextContent("bars 0.24 mm wide");
    expect(hint).toHaveTextContent("at least 0.25 mm");
    expect(hint).toHaveTextContent("at least 61 mm wide");
  });

  test("says nothing when the bars print", async () => {
    answerCode128Fit({ ...THIN_BARS, barWidthMm: 0.33, fits: true });
    renderEditor(presetWith({ widthMm: 76, heightMm: 25 }));

    await waitFor(() => expect(code128FitCalls()).toHaveLength(1));
    expect(
      screen.queryByTestId("label-barcode-width-hint"),
    ).not.toBeInTheDocument();
  });

  test("checks an order label's bare lab number", async () => {
    answerCode128Fit(THIN_BARS);
    renderEditor(presetWith({ printsPerSample: false, printsPerOrder: true }));

    await waitFor(() => expect(code128FitCalls()).toHaveLength(1));
    expect(code128FitCalls()[0][0]).toBe(
      "/api/labelPresets/code128Fit?widthMm=40&perSample=false",
    );
  });

  test("does not check a 2D preset, and choosing one clears the warning", async () => {
    answerCode128Fit(THIN_BARS);
    renderEditor(presetWith({}));
    await screen.findByTestId("label-barcode-width-hint");

    fireEvent.click(screen.getByText("DATAMATRIX"));

    await waitFor(() =>
      expect(
        screen.queryByTestId("label-barcode-width-hint"),
      ).not.toBeInTheDocument(),
    );
    getFromOpenElisServer.mockClear();
    renderEditor(
      presetWith({ id: 8, barcodeType: "QR", printsPerContainer: true }),
    );
    await new Promise((resolve) => setTimeout(resolve, 400));
    expect(code128FitCalls()).toHaveLength(0);
    expect(containerFitCalls()).toHaveLength(0);
  });

  test("warns that a container code is too long for Code 128 on the label", async () => {
    answerCode128Fit(THIN_BARS);
    renderEditor(
      presetWith({ printsPerSample: false, printsPerContainer: true }),
    );

    const hint = await screen.findByTestId("label-container-barcode-hint");

    expect(containerFitCalls()[0][0]).toBe(
      "/api/labelPresets/containerCode128Fit?widthMm=40&heightMm=15",
    );
    expect(code128FitCalls()).toHaveLength(0);
    expect(hint).toHaveTextContent("77-character code");
    expect(hint).toHaveTextContent("On a 40 x 15 mm label");
    expect(hint).toHaveTextContent("bars 0.03 mm wide");
    expect(hint).toHaveTextContent("at least 0.25 mm");
    expect(hint).toHaveTextContent("choose QR or DATAMATRIX");
    expect(
      screen.queryByTestId("label-barcode-width-hint"),
    ).not.toBeInTheDocument();
  });

  test("checks a preset's specimen labels and container labels each against their own code", async () => {
    answerCode128Fit(THIN_BARS);
    renderEditor(presetWith({ printsPerContainer: true }));

    expect(
      await screen.findByTestId("label-container-barcode-hint"),
    ).toBeInTheDocument();
    expect(
      await screen.findByTestId("label-barcode-width-hint"),
    ).toHaveTextContent("DEV01260000000000001.1");
  });

  test("rechecks a container label at its new size and clears the warning when containers are off", async () => {
    answerCode128Fit(THIN_BARS);
    renderEditor(
      presetWith({ printsPerSample: false, printsPerContainer: true }),
    );
    await screen.findByTestId("label-container-barcode-hint");

    fireEvent.change(
      screen.getByLabelText(messages["admin.labelPresets.field.heightMm"]),
      { target: { value: "30" } },
    );
    await waitFor(() =>
      expect(containerFitCalls().map(([url]) => url)).toContain(
        "/api/labelPresets/containerCode128Fit?widthMm=40&heightMm=30",
      ),
    );
    fireEvent.click(
      screen.getByLabelText(messages["admin.labelPresets.scope.container"]),
    );

    await waitFor(() =>
      expect(
        screen.queryByTestId("label-container-barcode-hint"),
      ).not.toBeInTheDocument(),
    );
  });

  test("rechecks the new width and never blocks the save", async () => {
    answerCode128Fit(THIN_BARS);
    putToOpenElisServerFullResponse.mockImplementation(
      (url, payload, callback) => callback({ status: 200 }),
    );
    const onClose = vi.fn();
    renderEditor(presetWith({}), onClose);
    await screen.findByTestId("label-barcode-width-hint");

    fireEvent.change(
      screen.getByLabelText(messages["admin.labelPresets.field.widthMm"]),
      { target: { value: "60" } },
    );
    await waitFor(() =>
      expect(code128FitCalls().map(([url]) => url)).toContain(
        "/api/labelPresets/code128Fit?widthMm=60&perSample=true",
      ),
    );
    fireEvent.click(screen.getByText(messages["label.button.save"]));

    await waitFor(() => expect(onClose).toHaveBeenCalledWith(true));
    expect(
      JSON.parse(putToOpenElisServerFullResponse.mock.calls[0][1]),
    ).toEqual(
      expect.objectContaining({ widthMm: 60, barcodeType: "CODE_128" }),
    );
  });

  // ── Submit behavior ──────────────────────────────────────────────────────

  test("calls postToOpenElisServerFullResponse on valid new preset submit", async () => {
    postToOpenElisServerFullResponse.mockImplementation(
      (url, payload, callback) => {
        callback({ status: 201 });
      },
    );

    const onClose = vi.fn();
    renderEditor(null, onClose);

    const nameInput = screen.getByLabelText(
      messages["admin.labelPresets.field.name"],
    );
    fireEvent.change(nameInput, { target: { value: "new preset" } });

    fireEvent.click(screen.getByText(messages["label.button.save"]));

    await waitFor(() => {
      expect(postToOpenElisServerFullResponse).toHaveBeenCalledWith(
        "/api/labelPresets",
        expect.any(String),
        expect.any(Function),
      );
    });
  });

  test("calls putToOpenElisServerFullResponse on valid edit submit", async () => {
    putToOpenElisServerFullResponse.mockImplementation(
      (url, payload, callback) => {
        callback({ status: 200 });
      },
    );

    const onClose = vi.fn();
    renderEditor(
      {
        id: 42,
        name: "existing preset",
        barcodeType: "CODE_128",
        heightMm: 20,
        widthMm: 40,
        printsPerSample: true,
        printsPerOrder: false,
        defaultPerSample: 1,
        maxPerSample: 5,
        defaultPerOrder: 0,
        maxPerOrder: 10,
        isActive: true,
        isSystem: false,
        fields: [],
      },
      onClose,
    );

    fireEvent.click(screen.getByText(messages["label.button.save"]));

    await waitFor(() => {
      expect(putToOpenElisServerFullResponse).toHaveBeenCalledWith(
        "/api/labelPresets/42",
        expect.any(String),
        expect.any(Function),
      );
    });
  });

  test("calls onClose with true after successful save", async () => {
    postToOpenElisServerFullResponse.mockImplementation(
      (url, payload, callback) => {
        callback({ status: 201 });
      },
    );

    const onClose = vi.fn();
    renderEditor(null, onClose);

    const nameInput = screen.getByLabelText(
      messages["admin.labelPresets.field.name"],
    );
    fireEvent.change(nameInput, { target: { value: "success preset" } });
    fireEvent.click(screen.getByText(messages["label.button.save"]));

    await waitFor(() => {
      expect(onClose).toHaveBeenCalledWith(true);
    });
  });

  // ── Payload shape and feedback (OGC-1227) ────────────────────────────────

  const presetWithServerFields = {
    id: 1,
    name: "Order Label",
    barcodeType: "CODE_128",
    heightMm: 25,
    widthMm: 76,
    printsPerSample: false,
    printsPerOrder: true,
    defaultPerSample: 0,
    maxPerSample: 10,
    defaultPerOrder: 1,
    maxPerOrder: 10,
    isActive: true,
    isSystem: true,
    fields: [
      {
        id: 11,
        lastupdated: 1789153178046,
        fieldKey: "LAB_NUMBER",
        sourceType: "SYSTEM",
        isRequired: true,
        displayOrder: 1,
      },
    ],
  };

  test("sends the name as stored and strips field entries to the form shape", async () => {
    putToOpenElisServerFullResponse.mockImplementation(
      (url, payload, callback) => {
        callback({ status: 200 });
      },
    );
    renderEditor(presetWithServerFields);

    fireEvent.click(screen.getByText(messages["label.button.save"]));

    await waitFor(() => {
      expect(putToOpenElisServerFullResponse).toHaveBeenCalled();
    });
    const payload = JSON.parse(
      putToOpenElisServerFullResponse.mock.calls[0][1],
    );
    expect(payload.name).toBe("Order Label");
    expect(payload.fields).toEqual([
      { fieldKey: "LAB_NUMBER", isRequired: true, displayOrder: 1 },
    ]);
  });

  test("sends a new preset's name as typed, trimmed and case preserved", async () => {
    postToOpenElisServerFullResponse.mockImplementation(
      (url, payload, callback) => {
        callback({ status: 201 });
      },
    );
    renderEditor();

    fireEvent.change(
      screen.getByLabelText(messages["admin.labelPresets.field.name"]),
      { target: { value: "  Mixed Case Preset  " } },
    );
    fireEvent.click(screen.getByText(messages["label.button.save"]));

    await waitFor(() => {
      expect(postToOpenElisServerFullResponse).toHaveBeenCalled();
    });
    const payload = JSON.parse(
      postToOpenElisServerFullResponse.mock.calls[0][1],
    );
    expect(payload.name).toBe("Mixed Case Preset");
    expect(payload.fields).toEqual([
      { fieldKey: "LAB_NUMBER", isRequired: true, displayOrder: 1 },
    ]);
  });

  test("names the server's status and reason when the save is rejected, and stays open", async () => {
    putToOpenElisServerFullResponse.mockImplementation(
      (url, payload, callback) => {
        callback({
          status: 400,
          text: () =>
            Promise.resolve(
              '{"messageKey":"error.request.unreadable","error":"Bad Request"}',
            ),
        });
      },
    );
    const onClose = vi.fn();
    renderEditor(presetWithServerFields, onClose);

    fireEvent.click(screen.getByText(messages["label.button.save"]));

    const notice = await screen.findByTestId("label-preset-editor-error");
    expect(notice).toHaveTextContent(messages["admin.labelPresets.saveFailed"]);
    expect(notice).toHaveTextContent("400");
    expect(notice).toHaveTextContent(messages["error.request.unreadable"]);
    expect(notice).not.toHaveTextContent("Bad Request");
    expect(onClose).not.toHaveBeenCalled();
  });

  test("shows a translated validation rule from a 422 response", async () => {
    putToOpenElisServerFullResponse.mockImplementation(
      (url, payload, callback) => {
        callback({
          status: 422,
          text: () =>
            Promise.resolve(
              '{"fieldErrors":[{"field":"fieldKeysAndOrdersUnique","defaultMessage":"{error.labelpreset.fields.unique}"}],"globalErrors":[]}',
            ),
        });
      },
    );
    renderEditor(presetWithServerFields);

    fireEvent.click(screen.getByText(messages["label.button.save"]));

    const notice = await screen.findByTestId("label-preset-editor-error");
    expect(notice).toHaveTextContent("422");
    expect(notice).toHaveTextContent(
      messages["error.labelpreset.fields.unique"],
    );
  });

  test("explains a request that got no response", async () => {
    putToOpenElisServerFullResponse.mockImplementation(
      (url, payload, callback) => {
        callback(undefined);
      },
    );
    renderEditor(presetWithServerFields);

    fireEvent.click(screen.getByText(messages["label.button.save"]));

    const notice = await screen.findByTestId("label-preset-editor-error");
    expect(notice).toHaveTextContent(
      messages["admin.labelPresets.saveFailed.noResponse"],
    );
  });

  // ── Sections rendered ────────────────────────────────────────────────────

  test("renders all four sections", () => {
    renderEditor();
    expect(
      screen.getByText(messages["admin.labelPresets.editor.section.basicInfo"]),
    ).toBeInTheDocument();
    expect(
      screen.getByText(
        messages["admin.labelPresets.editor.section.dimensions"],
      ),
    ).toBeInTheDocument();
    expect(
      screen.getByText(
        messages["admin.labelPresets.editor.section.barcodeSettings"],
      ),
    ).toBeInTheDocument();
    expect(
      screen.getByText(
        messages["admin.labelPresets.editor.section.printScope"],
      ),
    ).toBeInTheDocument();
  });
});
