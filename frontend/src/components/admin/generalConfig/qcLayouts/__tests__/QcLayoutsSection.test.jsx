import React from "react";
import {
  cleanup,
  fireEvent,
  render,
  screen,
  within,
} from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { QueryClientProvider } from "@tanstack/react-query";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../../../languages/en.json";

vi.mock("../../../../utils/Utils", () => ({
  fetchFromOpenElisServer: vi.fn(),
  postToOpenElisServerFullResponse: vi.fn(),
  putToOpenElisServerFullResponse: vi.fn(),
}));

import QcLayoutsSection, {
  draftError,
  draftPayload,
  toDraft,
} from "../QcLayoutsSection";
import {
  fetchFromOpenElisServer,
  postToOpenElisServerFullResponse,
  putToOpenElisServerFullResponse,
} from "../../../../utils/Utils";
import { createQueryClient } from "../../../../utils/queryClient";

const plate = {
  id: 4,
  name: "Plate 12",
  testSectionId: "3",
  testSectionName: "Biochemistry",
  capacity: 12,
  active: true,
  samplePlaces: 9,
  slots: [
    { slot: 1, kind: "BLANK", controlLevel: null, duplicateOfSlot: null },
    { slot: 2, kind: "CONTROL", controlLevel: "LOW", duplicateOfSlot: null },
    { slot: 12, kind: "CONTROL", controlLevel: "HIGH", duplicateOfSlot: null },
  ],
  tests: [
    { testId: "21", testName: "Glucose", isDefault: true },
    { testId: "22", testName: "Urea", isDefault: false },
  ],
};
const retired = {
  ...plate,
  id: 5,
  name: "Old strip",
  active: false,
  capacity: 8,
  samplePlaces: 7,
  slots: [
    { slot: 4, kind: "DUPLICATE", controlLevel: null, duplicateOfSlot: 3 },
  ],
  tests: [{ testId: "22", testName: "Urea", isDefault: false }],
};

let layouts;

const respond = (body, ok = true) => ({ ok, json: async () => body });

const renderSection = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <QueryClientProvider client={createQueryClient()}>
        <QcLayoutsSection />
      </QueryClientProvider>
    </IntlProvider>,
  );

const modal = () => document.getElementById("qc-layout-modal");
const saveButton = () => within(modal()).getByRole("button", { name: "Save" });

describe("QC layouts on Workplan Configuration (OGC-1200 FR-I5)", () => {
  beforeEach(() => {
    cleanup();
    layouts = [plate, retired];
    vi.mocked(fetchFromOpenElisServer).mockReset();
    vi.mocked(fetchFromOpenElisServer).mockImplementation(async (url) => {
      if (url === "/rest/qc-layouts") return layouts;
      if (url === "/rest/displayList/TEST_SECTION_ACTIVE") {
        return [
          { id: "3", value: "Biochemistry" },
          { id: "5", value: "Hematology" },
        ];
      }
      if (url === "/rest/qc-layouts/tests?testSectionId=3") {
        return [
          { id: "21", value: "Glucose" },
          { id: "22", value: "Urea" },
        ];
      }
      if (url === "/rest/qc-layouts/tests?testSectionId=5") {
        return [{ id: "31", value: "Hemoglobin" }];
      }
      throw new Error(`unexpected read ${url}`);
    });
    vi.mocked(postToOpenElisServerFullResponse).mockReset();
    vi.mocked(putToOpenElisServerFullResponse).mockReset();
  });

  it("lists the active layouts with their tests and QC positions", async () => {
    renderSection();

    const row = await screen.findByTestId("qc-layout-row-4");
    expect(row).toHaveTextContent("Plate 12");
    expect(row).toHaveTextContent("Biochemistry");
    expect(row).toHaveTextContent("GlucoseDefault");
    expect(row).toHaveTextContent("Urea");
    expect(row).toHaveTextContent("12 (9 for samples)");
    expect(row).toHaveTextContent("1 Blank, 2 Control Low, 12 Control High");
    expect(row).toHaveTextContent("Active");
    expect(screen.queryByTestId("qc-layout-row-5")).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole("switch", { name: "Show deactivated" }));

    const old = await screen.findByTestId("qc-layout-row-5");
    expect(old).toHaveTextContent("Deactivated");
    expect(old).toHaveTextContent("4 Duplicate of 3");
    expect(
      within(old).queryByRole("button", { name: "Edit" }),
    ).not.toBeInTheDocument();
    expect(
      within(old).getByRole("button", { name: "Reactivate" }),
    ).toBeInTheDocument();
  });

  it("says when there is no layout yet", async () => {
    layouts = [];
    renderSection();
    expect(await screen.findByTestId("qc-layouts-empty")).toHaveTextContent(
      "No QC layout yet.",
    );
  });

  it("adds a layout once it has a name, a lab unit, positions and a test", async () => {
    vi.mocked(postToOpenElisServerFullResponse).mockImplementation(
      (_url, _body, callback) =>
        callback(respond({ ...plate, id: 9, name: "Run of 10" })),
    );
    renderSection();
    await screen.findByTestId("qc-layout-row-4");

    fireEvent.click(screen.getByRole("button", { name: "Add QC layout" }));
    expect(saveButton()).toBeDisabled();

    fireEvent.change(within(modal()).getByLabelText(/^Name/), {
      target: { value: "Run of 10" },
    });
    fireEvent.change(within(modal()).getByLabelText(/^Lab unit/), {
      target: { value: "3" },
    });
    fireEvent.change(within(modal()).getByLabelText(/^Positions per run/), {
      target: { value: "10" },
    });
    expect(saveButton()).toBeDisabled();
    expect(
      within(modal()).getByText(
        "Choose at least one test the layout applies to.",
      ),
    ).toBeInTheDocument();

    const tests = within(modal()).getByRole("combobox", { name: /Tests/ });
    await waitFor(() =>
      expect(tests.closest(".cds--multi-select")).not.toHaveClass(
        "cds--multi-select--disabled",
      ),
    );
    fireEvent.click(tests);
    fireEvent.click(await screen.findByRole("option", { name: "Glucose" }));
    fireEvent.click(
      within(modal()).getByLabelText("Default layout for Glucose"),
    );

    fireEvent.click(
      within(modal()).getByRole("button", { name: "Add QC position" }),
    );
    fireEvent.change(within(modal()).getByLabelText("Holds"), {
      target: { value: "CONTROL" },
    });
    expect(saveButton()).toBeDisabled();
    fireEvent.change(within(modal()).getByLabelText("Control level"), {
      target: { value: "NORMAL" },
    });
    expect(
      within(modal()).getByTestId("qc-layout-sample-places"),
    ).toHaveTextContent("Positions for samples: 9");
    expect(saveButton()).toBeEnabled();

    fireEvent.click(saveButton());

    const [url, body] = vi.mocked(postToOpenElisServerFullResponse).mock
      .calls[0];
    expect(url).toBe("/rest/qc-layouts");
    expect(JSON.parse(body)).toEqual({
      name: "Run of 10",
      testSectionId: "3",
      capacity: 10,
      slots: [
        {
          slot: 1,
          kind: "CONTROL",
          controlLevel: "NORMAL",
          duplicateOfSlot: null,
        },
      ],
      tests: [{ testId: "21", isDefault: true }],
    });
    expect(await screen.findByTestId("qc-layouts-notice")).toHaveTextContent(
      "QC layout Run of 10 saved.",
    );
    expect(modal()).toBeNull();
  });

  it("shows the server's refusal where the user can see it and keeps the editor open", async () => {
    const scrolled = vi.spyOn(Element.prototype, "scrollIntoView");
    vi.mocked(putToOpenElisServerFullResponse).mockImplementation(
      (_url, _body, callback) =>
        callback(
          respond(
            {
              message:
                "Plate 12 is already the default layout of Glucose. Clear that default first.",
            },
            false,
          ),
        ),
    );
    renderSection();
    const row = await screen.findByTestId("qc-layout-row-4");

    fireEvent.click(within(row).getByRole("button", { name: "Edit" }));

    expect(within(modal()).getByLabelText(/^Name/)).toHaveValue("Plate 12");
    expect(within(modal()).getByLabelText(/^Lab unit/)).toBeDisabled();
    expect(
      within(modal()).getByTestId("qc-layout-sample-places"),
    ).toHaveTextContent("Positions for samples: 9");
    await waitFor(() => expect(saveButton()).toBeEnabled());

    fireEvent.click(saveButton());

    expect(vi.mocked(putToOpenElisServerFullResponse).mock.calls[0][0]).toBe(
      "/rest/qc-layouts/4",
    );
    const refusal = await screen.findByTestId("qc-layout-refusal");
    expect(refusal).toHaveTextContent(
      "Plate 12 is already the default layout of Glucose. Clear that default first.",
    );
    await waitFor(() =>
      expect(
        scrolled.mock.contexts.some((element) => element.contains(refusal)),
      ).toBe(true),
    );
    expect(modal()).not.toBeNull();
    scrolled.mockRestore();
  });

  it("deactivates a layout and says so", async () => {
    vi.mocked(putToOpenElisServerFullResponse).mockImplementation(
      (_url, _body, callback) => callback(respond({ ...plate, active: false })),
    );
    renderSection();
    const row = await screen.findByTestId("qc-layout-row-4");

    fireEvent.click(within(row).getByRole("button", { name: "Deactivate" }));

    expect(vi.mocked(putToOpenElisServerFullResponse).mock.calls[0][0]).toBe(
      "/rest/qc-layouts/4/active?active=false",
    );
    expect(await screen.findByTestId("qc-layouts-notice")).toHaveTextContent(
      "QC layout Plate 12 deactivated.",
    );
  });

  it("says why a layout could not come back", async () => {
    vi.mocked(putToOpenElisServerFullResponse).mockImplementation(
      (_url, _body, callback) =>
        callback(
          respond(
            {
              message:
                "Plate 12 is already the default layout of Urea. Clear that default first.",
            },
            false,
          ),
        ),
    );
    renderSection();
    await screen.findByTestId("qc-layout-row-4");
    fireEvent.click(screen.getByRole("switch", { name: "Show deactivated" }));
    const old = await screen.findByTestId("qc-layout-row-5");

    fireEvent.click(within(old).getByRole("button", { name: "Reactivate" }));

    expect(vi.mocked(putToOpenElisServerFullResponse).mock.calls[0][0]).toBe(
      "/rest/qc-layouts/5/active?active=true",
    );
    expect(await screen.findByTestId("qc-layouts-notice")).toHaveTextContent(
      "Plate 12 is already the default layout of Urea. Clear that default first.",
    );
  });
});

describe("QC layout draft", () => {
  const whole = () => ({
    ...toDraft(null),
    name: "Run",
    testSectionId: "3",
    capacity: 4,
    tests: [{ testId: "21", testName: "Glucose", isDefault: false }],
  });

  it("asks for what is missing, one thing at a time", () => {
    expect(draftError({ ...whole(), name: "  " })).toBe("name");
    expect(draftError({ ...whole(), testSectionId: "" })).toBe("labUnit");
    expect(draftError({ ...whole(), capacity: 0 })).toBe("capacity");
    expect(draftError({ ...whole(), capacity: 385 })).toBe("capacity");
    expect(draftError({ ...whole(), capacity: "" })).toBe("capacity");
    expect(draftError({ ...whole(), tests: [] })).toBe("tests");
    expect(draftError(whole())).toBeNull();
  });

  it("needs a place for each QC position, a level for each control and one sample", () => {
    const slot = (fields) => ({
      slot: 1,
      kind: "BLANK",
      controlLevel: "",
      duplicateOfSlot: "",
      ...fields,
    });
    expect(draftError({ ...whole(), slots: [slot({ slot: "" })] })).toBe(
      "slots",
    );
    expect(draftError({ ...whole(), slots: [slot({ kind: "CONTROL" })] })).toBe(
      "slots",
    );
    expect(
      draftError({
        ...whole(),
        slots: [1, 2, 3, 4].map((place) => slot({ slot: place })),
      }),
    ).toBe("noSample");
    expect(
      draftError({
        ...whole(),
        slots: [1, 2, 3].map((place) => slot({ slot: place })),
      }),
    ).toBeNull();
  });

  it("sends a level only for a control and a repeated slot only for a duplicate", () => {
    const payload = draftPayload({
      ...whole(),
      capacity: "6",
      slots: [
        { slot: "1", kind: "BLANK", controlLevel: "LOW", duplicateOfSlot: "3" },
        { slot: 2, kind: "CONTROL", controlLevel: "HIGH", duplicateOfSlot: 3 },
        {
          slot: 4,
          kind: "DUPLICATE",
          controlLevel: "LOW",
          duplicateOfSlot: "",
        },
        { slot: 5, kind: "DUPLICATE", controlLevel: "", duplicateOfSlot: "3" },
      ],
    });
    expect(payload.capacity).toBe(6);
    expect(payload.slots).toEqual([
      { slot: 1, kind: "BLANK", controlLevel: null, duplicateOfSlot: null },
      { slot: 2, kind: "CONTROL", controlLevel: "HIGH", duplicateOfSlot: null },
      { slot: 4, kind: "DUPLICATE", controlLevel: null, duplicateOfSlot: null },
      { slot: 5, kind: "DUPLICATE", controlLevel: null, duplicateOfSlot: 3 },
    ]);
  });
});
