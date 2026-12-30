import React from "react";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";

const getFromOpenElisServerV2 = vi.fn();

vi.mock("../../layout/Layout", () => ({
  NotificationContext: React.createContext({ addNotification: vi.fn() }),
}));
vi.mock("../../utils/Utils", () => ({
  getFromOpenElisServerV2: (...args) => getFromOpenElisServerV2(...args),
}));

import SampleAssignmentModal from "../SampleAssignmentModal";

const sample = (sampleItemId, accessionNumber, ...destinationFacilityIds) => ({
  sampleItemId,
  accessionNumber,
  destinationFacilityIds,
  referralTests: [],
});

describe("SampleAssignmentModal: samples for the box's destination", () => {
  beforeEach(() => {
    getFromOpenElisServerV2.mockReset();
    getFromOpenElisServerV2.mockResolvedValue([
      sample("1", "FOR-THIS-LAB", "11"),
      sample("2", "FOR-ANOTHER-LAB", "12"),
      sample("3", "NO-LAB-YET"),
      sample("4", "FOR-BOTH-LABS", "12", "11"),
    ]);
  });

  it("does not offer a sample referred to another lab", async () => {
    render(
      <IntlProvider locale="en" messages={messages}>
        <SampleAssignmentModal
          open
          onClose={vi.fn()}
          onAddSample={vi.fn()}
          destinationFacilityId={11}
        />
      </IntlProvider>,
    );
    expect(await screen.findByText("FOR-THIS-LAB")).toBeInTheDocument();
    expect(screen.getByText("NO-LAB-YET")).toBeInTheDocument();
    expect(screen.getByText("FOR-BOTH-LABS")).toBeInTheDocument();
    expect(screen.queryByText("FOR-ANOTHER-LAB")).not.toBeInTheDocument();
  });
});
