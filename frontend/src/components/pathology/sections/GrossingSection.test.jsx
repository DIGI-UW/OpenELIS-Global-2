import React from "react";
import { vi } from "vitest";
import { render } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";
import GrossingSection from "./GrossingSection";

const baseProps = {
  caseInfo: {
    status: "GROSSING",
    grossExam: "",
    blocks: [],
    assignedTechnicianId: "10",
  },
  updateCase: vi.fn(),
  readOnly: false,
  tissueTypes: [],
  decalcificationFlagFrozen: false,
  dirty: false,
  saving: false,
  moving: false,
  onDeactivate: vi.fn(),
  grossExamHere: true,
};

const renderSection = (technicianUsers) => (
  <IntlProvider locale="en" messages={messages}>
    <GrossingSection {...baseProps} technicianUsers={technicianUsers} />
  </IntlProvider>
);

describe("GrossingSection technician options", () => {
  it("preserves option DOM identity when an earlier technician is removed", () => {
    const users = [
      { id: "10", value: "Tech One" },
      { id: "20", value: "Tech Two" },
    ];
    const { container, rerender } = render(renderSection(users));
    const select = container.querySelector("#assignedTechnician");
    const techTwoOption = select.querySelector('option[value="20"]');
    expect(techTwoOption).not.toBeNull();

    rerender(renderSection(users.slice(1)));

    expect(select.querySelector('option[value="20"]')).toBe(techTwoOption);
  });
});
