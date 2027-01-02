import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";
import { vi } from "vitest";
import BreakpointRuleModal from "./BreakpointRuleModal";

vi.mock("../../microbiology/OrganismSearch", async (original) => ({
  ...(await original()),
  searchOrganisms: () => Promise.resolve([]),
  getOrganism: () =>
    Promise.resolve({ id: "organism-1", label: "Escherichia coli" }),
}));

test("an any-organism rule can be saved", () => {
  render(
    <IntlProvider locale="en" messages={messages}>
      <BreakpointRuleModal
        value={{
          id: "rule-1",
          organismId: "",
          organismGroup: "",
          antibioticId: "agent-1",
          method: "MIC",
          breakpointType: "MIC",
          susceptibleValue: 1,
        }}
        organisms={[{ id: "organism-1", label: "Escherichia coli" }]}
        organismGroups={[]}
        antibiotics={[{ id: "agent-1", label: "Ciprofloxacin" }]}
        specimenTypes={[]}
        onClose={() => {}}
        onSave={() => {}}
      />
    </IntlProvider>,
  );

  expect(screen.getByRole("button", { name: "Save" })).toBeEnabled();
  expect(screen.getByRole("combobox", { name: "Organism" })).toHaveAttribute(
    "placeholder",
    "Any organism",
  );
});

test("a zone rule needs its disk content before it can be saved", () => {
  const onSave = vi.fn();
  render(
    <IntlProvider locale="en" messages={messages}>
      <BreakpointRuleModal
        value={{
          organismId: "organism-1",
          antibioticId: "agent-1",
          method: "ZONE",
          breakpointType: "ZONE",
          susceptibleValue: 20,
          resistantValue: 17,
        }}
        organisms={[{ id: "organism-1", label: "Escherichia coli" }]}
        organismGroups={[]}
        antibiotics={[{ id: "agent-1", label: "Ciprofloxacin" }]}
        specimenTypes={[]}
        onClose={() => {}}
        onSave={onSave}
      />
    </IntlProvider>,
  );

  const save = screen.getByRole("button", { name: "Save" });
  expect(save).toBeDisabled();
  fireEvent.change(screen.getByLabelText(/Disk content/), {
    target: { value: "30ug" },
  });
  expect(save).toBeEnabled();
  fireEvent.click(save);
  expect(onSave).toHaveBeenCalledWith(
    expect.objectContaining({ diskContent: "30ug" }),
  );
});

test("a rule can be set for one AST technique, which sets its breakpoint type", () => {
  render(
    <IntlProvider locale="en" messages={messages}>
      <BreakpointRuleModal
        value={{
          antibioticId: "agent-1",
          method: "MIC",
          breakpointType: "MIC",
        }}
        organisms={[]}
        organismGroups={[]}
        antibiotics={[{ id: "agent-1", label: "Isoniazid" }]}
        specimenTypes={[]}
        onClose={() => {}}
        onSave={() => {}}
      />
    </IntlProvider>,
  );

  const method = screen.getByLabelText("Method");
  expect(
    within(method).getByRole("option", { name: "MGIT (liquid culture)" }),
  ).toHaveValue("MGIT");
  fireEvent.change(method, { target: { value: "DISK_DIFFUSION" } });
  expect(screen.getByLabelText("Breakpoint type")).toHaveValue("ZONE");
});
