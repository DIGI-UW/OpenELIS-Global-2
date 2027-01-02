import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import DisplayOrderSection from "./DisplayOrderSection";
import TestSectionSelectForm from "../../../workplan/TestSectionSelectForm";
import {
  getFromOpenElisServer,
  putToOpenElisServer,
} from "../../../utils/Utils";
import messages from "../../../../languages/en.json";

vi.mock("../../../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(),
    putToOpenElisServer: vi.fn(),
  };
});

const INITIAL_UNITS = [
  { id: "10", name: "Hematology", isActive: true, sortOrder: 1 },
  { id: "20", name: "Biochemistry", isActive: true, sortOrder: 2 },
  { id: "30", name: "Microbiology", isActive: false, sortOrder: 3 },
];

const renderSection = (labUnitId = "20") =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <DisplayOrderSection labUnitId={labUnitId} />
    </IntlProvider>,
  );

describe("LabUnitManagement DisplayOrderSection (T210 & T213)", () => {
  let serverUnits;

  beforeEach(() => {
    vi.clearAllMocks();
    serverUnits = INITIAL_UNITS.map((unit) => ({ ...unit }));

    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/lab-units-management") {
        callback({ success: true, data: serverUnits });
      } else if (url.startsWith("/rest/user-test-sections/")) {
        callback(
          serverUnits
            .filter((unit) => unit.isActive)
            .map((unit) => ({ id: unit.id, value: unit.name })),
        );
      } else {
        callback(undefined);
      }
    });

    putToOpenElisServer.mockImplementation((url, body, callback) => {
      const match = url.match(
        /\/rest\/lab-units-management\/(\d+)\/display-order/,
      );
      if (match) {
        const movedId = match[1];
        const { position } = JSON.parse(body);
        const next = [...serverUnits];
        const currentIndex = next.findIndex((u) => String(u.id) === movedId);
        if (currentIndex >= 0) {
          const [moved] = next.splice(currentIndex, 1);
          const targetIndex = Math.max(0, Math.min(position - 1, next.length));
          next.splice(targetIndex, 0, moved);
          serverUnits = next.map((u, idx) => ({ ...u, sortOrder: idx + 1 }));
        }
      }
      callback(200);
    });
  });

  test("renders lab units in order and highlights the active unit", async () => {
    renderSection("20");

    expect(await screen.findByText("Hematology")).toBeInTheDocument();
    const rows = screen.getAllByRole("row");
    // Header + 3 data rows
    expect(rows).toHaveLength(4);
    expect(rows[1]).toHaveTextContent("1");
    expect(rows[1]).toHaveTextContent("Hematology");
    expect(rows[2]).toHaveTextContent("2");
    expect(rows[2]).toHaveTextContent("Biochemistry");
    expect(rows[2]).toHaveTextContent(
      messages["label.labUnit.displayOrder.current"],
    );
    expect(rows[3]).toHaveTextContent("3");
    expect(rows[3]).toHaveTextContent("Microbiology");
  });

  test("reorders via drag-and-drop and persists the 1-based position", async () => {
    renderSection("20");
    await screen.findByText("Hematology");

    const rows = screen.getAllByRole("row");
    // Drag Microbiology (row index 3 -> position 1, Hematology row index 1)
    fireEvent.dragStart(rows[3]);
    fireEvent.dragOver(rows[1]);
    fireEvent.drop(rows[1]);

    await waitFor(() =>
      expect(putToOpenElisServer).toHaveBeenCalledWith(
        "/rest/lab-units-management/30/display-order",
        JSON.stringify({ position: 1 }),
        expect.any(Function),
      ),
    );
    expect(
      await screen.findByText(messages["label.labUnit.displayOrder.saved"]),
    ).toBeInTheDocument();

    const updatedRows = screen.getAllByRole("row");
    expect(updatedRows[1]).toHaveTextContent("Microbiology");
    expect(updatedRows[2]).toHaveTextContent("Hematology");
    expect(updatedRows[3]).toHaveTextContent("Biochemistry");
  });

  test("clears drag state on dragEnd so a cancelled drag does not trigger reorder on later drop", async () => {
    renderSection("20");
    await screen.findByText("Hematology");

    const rows = screen.getAllByRole("row");
    // Start dragging Microbiology (row index 3 -> index 2), then cancel without dropping on a target row
    fireEvent.dragStart(rows[3]);
    fireEvent.dragEnd(rows[3]);

    // A later drop event without a new dragStart must be a no-op
    fireEvent.drop(rows[1]);

    expect(putToOpenElisServer).not.toHaveBeenCalled();
    const unchangedRows = screen.getAllByRole("row");
    expect(unchangedRows[1]).toHaveTextContent("Hematology");
    expect(unchangedRows[2]).toHaveTextContent("Biochemistry");
    expect(unchangedRows[3]).toHaveTextContent("Microbiology");
  });

  test("reorders via accessible Move Up and Move Down buttons without reloading or unmounting the table", async () => {
    let resolveSave;
    putToOpenElisServer.mockImplementation((_url, _body, callback) => {
      resolveSave = () => callback(200);
    });
    const user = userEvent.setup();
    renderSection("20");
    await screen.findByText("Hematology");
    expect(getFromOpenElisServer).toHaveBeenCalledTimes(1);

    const moveUpButtons = screen.getAllByRole("button", {
      name: /Move up/i,
    });
    const moveDownButtons = screen.getAllByRole("button", {
      name: /Move down/i,
    });

    expect(moveUpButtons[0]).toBeDisabled();
    expect(moveDownButtons[2]).toBeDisabled();

    // Move Microbiology (row index 2) up to position 2 so Move Up stays enabled
    const moveUpMicrobiology = moveUpButtons[2];
    moveUpMicrobiology.focus();
    await user.click(moveUpMicrobiology);

    expect(
      screen.queryByText(messages["label.labUnit.displayOrder.loading"]),
    ).not.toBeInTheDocument();

    resolveSave();

    await waitFor(() =>
      expect(putToOpenElisServer).toHaveBeenCalledWith(
        "/rest/lab-units-management/30/display-order",
        JSON.stringify({ position: 2 }),
        expect.any(Function),
      ),
    );
    expect(
      await screen.findByText(messages["label.labUnit.displayOrder.saved"]),
    ).toBeInTheDocument();
    expect(
      screen.queryByText(messages["label.labUnit.displayOrder.loading"]),
    ).not.toBeInTheDocument();
    // Should keep optimistic order on success without calling load() again
    expect(getFromOpenElisServer).toHaveBeenCalledTimes(1);
    expect(moveUpMicrobiology).toHaveFocus();

    const updatedRows = screen.getAllByRole("row");
    expect(updatedRows[1]).toHaveTextContent("Hematology");
    expect(updatedRows[2]).toHaveTextContent("Microbiology");
    expect(updatedRows[3]).toHaveTextContent("Biochemistry");
  });

  test("returns keyboard focus to the moved lab unit's button once the move is saved", async () => {
    let resolveSave;
    putToOpenElisServer.mockImplementation((_url, _body, callback) => {
      resolveSave = () => callback(200);
    });
    const user = userEvent.setup();
    renderSection("20");
    await screen.findByText("Hematology");

    screen.getByRole("button", { name: "Move down Hematology" }).focus();
    await user.keyboard("{Enter}");
    resolveSave();

    await waitFor(() =>
      expect(
        screen.getByRole("button", { name: "Move down Hematology" }),
      ).toHaveFocus(),
    );
    const rows = screen.getAllByRole("row");
    expect(rows[1]).toHaveTextContent("Biochemistry");
    expect(rows[2]).toHaveTextContent("Hematology");

    screen.getByRole("button", { name: "Move down Hematology" }).focus();
    await user.keyboard("{Enter}");
    resolveSave();

    await waitFor(() =>
      expect(
        screen.getByRole("button", { name: "Move up Hematology" }),
      ).toHaveFocus(),
    );
    expect(screen.getAllByRole("row")[3]).toHaveTextContent("Hematology");
  });

  test("reloads server order and displays error notification when save fails", async () => {
    putToOpenElisServer.mockImplementation((_url, _body, callback) => {
      callback(500);
    });
    const user = userEvent.setup();
    renderSection("20");
    await screen.findByText("Hematology");

    const moveUpButtons = screen.getAllByRole("button", {
      name: /Move up/i,
    });
    await user.click(moveUpButtons[1]);

    expect(
      await screen.findByText(messages["label.labUnit.displayOrder.saveError"]),
    ).toBeInTheDocument();
    const rows = screen.getAllByRole("row");
    expect(rows[1]).toHaveTextContent("Hematology");
    expect(rows[2]).toHaveTextContent("Biochemistry");
  });

  test("supports direct position input save and verifies downstream workplan picker preserves the returned order (mocked API, T213)", async () => {
    const user = userEvent.setup();
    renderSection("20");
    await screen.findByText("Hematology");

    const positionInput = screen.getByLabelText(
      messages["label.labUnit.displayOrder"],
    );
    fireEvent.change(positionInput, { target: { value: "1" } });
    await user.click(
      screen.getByRole("button", {
        name: messages["button.save"] || "Save",
      }),
    );

    await waitFor(() =>
      expect(putToOpenElisServer).toHaveBeenCalledWith(
        "/rest/lab-units-management/20/display-order",
        JSON.stringify({ position: 1 }),
        expect.any(Function),
      ),
    );
    const updatedRows = screen.getAllByRole("row");
    expect(updatedRows[1]).toHaveTextContent("Biochemistry");
    expect(updatedRows[2]).toHaveTextContent("Hematology");

    // Downstream Workplan lab unit selector reads /rest/user-test-sections/Results.
    // Here getFromOpenElisServer reads the mocked updated list to verify client-side
    // order preservation (real persistence & DisplayListService refresh happen on backend).
    render(
      <IntlProvider locale="en" messages={messages}>
        <TestSectionSelectForm value={vi.fn()} title="Workplan Unit" />
      </IntlProvider>,
    );

    const picker = await screen.findByRole("combobox", {
      name: "Workplan Unit",
    });
    await user.click(picker);
    const options = screen
      .getAllByRole("option")
      .map((option) => option.textContent);
    expect(options).toEqual(["Biochemistry", "Hematology"]);
  });
});
