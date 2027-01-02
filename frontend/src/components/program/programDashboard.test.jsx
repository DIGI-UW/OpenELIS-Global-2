import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { vi } from "vitest";
import messages from "../../languages/en.json";
import ProgramDashboard from "./programDashboard";

const { mockGetFromOpenElisServer } = vi.hoisted(() => ({
  mockGetFromOpenElisServer: vi.fn(),
}));

vi.mock("../utils/Utils", () => ({
  getFromOpenElisServer: mockGetFromOpenElisServer,
}));

vi.mock("../patient/photoManagement/photoAvatar/AyncAvatar", () => ({
  default: () => <span data-testid="avatar" />,
}));

const renderDashboard = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <MemoryRouter>
        <ProgramDashboard />
      </MemoryRouter>
    </IntlProvider>,
  );

describe("ProgramDashboard search behavior", () => {
  beforeEach(() => {
    mockGetFromOpenElisServer.mockReset();
  });

  it("clears previous rows and sets total entries to 0 when search has no match", async () => {
    mockGetFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/programSamplesList") {
        callback({
          totalEntries: 2,
          orderProgramsDashboardForm: {
            paging: { currentPage: 1, totalPages: 1 },
            orderPrograms: [
              {
                programSampleId: 101,
                patientPK: "1",
                firstName: "Alice",
                lastName: "Smith",
                programName: "Routine Testing",
                programCode: "RT",
                accessionNumber: "LAB-001",
                receivedDate: "2026-12-20T00:00:00Z",
                questionnaireResponseUuid: "uuid-1",
              },
              {
                programSampleId: 102,
                patientPK: "2",
                firstName: "Bob",
                lastName: "Jones",
                programName: "HIV Program",
                programCode: "HIV",
                accessionNumber: "LAB-002",
                receivedDate: "2026-12-21T00:00:00Z",
                questionnaireResponseUuid: "uuid-2",
              },
            ],
          },
        });
        return;
      }

      if (url === "/rest/programSamplesList?filter=NOSUCHLAB") {
        callback({
          totalEntries: 0,
          orderProgramsDashboardForm: {},
        });
      }
    });

    renderDashboard();

    await waitFor(() => {
      expect(screen.getByText("LAB-001")).toBeInTheDocument();
      expect(screen.getByText("LAB-002")).toBeInTheDocument();
      expect(screen.getByText("2 items on this page")).toBeInTheDocument();
    });

    const searchInput = screen.getByRole("searchbox", {
      name: messages["sampleManagement.search.label"],
    });
    fireEvent.change(searchInput, { target: { value: "NOSUCHLAB" } });

    await waitFor(() => {
      expect(screen.queryByText("LAB-001")).not.toBeInTheDocument();
      expect(screen.queryByText("LAB-002")).not.toBeInTheDocument();
      expect(screen.getByText("0")).toBeInTheDocument();
    });

    expect(screen.getByText("0 items on this page")).toBeInTheDocument();
  });

  it("handles a null orderPrograms field without crashing", async () => {
    mockGetFromOpenElisServer.mockImplementation((url, callback) => {
      callback({
        totalEntries: 0,
        orderProgramsDashboardForm: {
          orderPrograms: null,
        },
      });
    });

    renderDashboard();

    await waitFor(() => {
      expect(screen.getByText("0")).toBeInTheDocument();
    });

    expect(screen.getByText("0 items on this page")).toBeInTheDocument();
  });
});
