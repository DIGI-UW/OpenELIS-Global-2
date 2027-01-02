import React from "react";
import { screen, within } from "@testing-library/react";
import "@testing-library/jest-dom";
import EquipmentSection, { statusOf, timeAgo } from "./EquipmentSection";
import { renderQa } from "../../qa/testUtils";

vi.mock("../../utils/Utils", async (importOriginal) => ({
  ...(await importOriginal()),
  fetchFromOpenElisServer: vi.fn(),
}));

import { fetchFromOpenElisServer } from "../../utils/Utils";

const minutesAgo = (minutes) =>
  new Date(Date.now() - minutes * 60000).toISOString();

describe("EquipmentSection", () => {
  it("tags each analyzer by status and says when it was last active", async () => {
    fetchFromOpenElisServer.mockResolvedValue([
      {
        id: "1",
        name: "Sysmex XN-550",
        samples: 1247,
        section: "Hematology",
        lastActivityAt: minutesAgo(2),
      },
      {
        id: "2",
        name: "GeneXpert IV",
        samples: 1,
        section: "Molecular Biology",
        lastActivityAt: minutesAgo(4 * 60),
      },
      {
        id: "3",
        name: "Roche cobas 4800",
        samples: 0,
        section: null,
        lastActivityAt: minutesAgo(2 * 24 * 60),
      },
    ]);
    renderQa(
      <EquipmentSection
        scope="30d"
        scopeLabel="Last 30 days"
        features={{ analyzers: true }}
      />,
    );

    const cards = await screen.findAllByTestId("mgmt-equipment-card");
    expect(cards.map((card) => card.querySelector("h4").textContent)).toEqual([
      "Sysmex XN-550",
      "GeneXpert IV",
      "Roche cobas 4800",
    ]);
    const tag = (card, text) =>
      within(card).getByText(text).closest(".cds--tag");
    expect(tag(cards[0], "Active")).toHaveClass("cds--tag--green");
    expect(tag(cards[1], "Quiet")).toHaveClass("qi-rate-tag--amber");
    expect(tag(cards[2], "No activity")).toHaveClass("cds--tag--red");
    expect(cards[0]).toHaveTextContent("1,247 samples · Last 30 days");
    expect(cards[1]).toHaveTextContent("1 sample · Last 30 days");
    expect(cards[0]).toHaveTextContent("Last activity: 2m ago");
    expect(cards[1]).toHaveTextContent("Last activity: 4h ago");
    expect(cards[2]).toHaveTextContent("0 samples · Last 30 days");
    expect(cards[2]).toHaveTextContent("Last activity: 2d ago");
  });

  it("shows the service status, the next due check and the last maintenance (OGC-1015 FR-D5)", async () => {
    fetchFromOpenElisServer.mockResolvedValue([
      {
        id: "1",
        name: "Balance B-03",
        samples: 0,
        section: null,
        lastActivityAt: null,
        serviceStatus: "OUT_OF_SERVICE",
        nextDueDate: "2026-12-19",
        nextDueState: "OVERDUE",
        nextDueEventType: "Calibration",
        lastMaintenanceDate: "2026-06-19",
        lastMaintenanceEventType: "Calibration",
      },
      {
        id: "2",
        name: "Pipette P-17",
        samples: 0,
        section: null,
        lastActivityAt: null,
        serviceStatus: "IN_SERVICE",
        nextDueDate: null,
        nextDueState: "NEVER_DONE",
        nextDueEventType: "Inspection",
      },
      {
        id: "3",
        name: "Sysmex XN-550",
        samples: 10,
        section: "Hematology",
        lastActivityAt: minutesAgo(2),
      },
    ]);
    renderQa(
      <EquipmentSection
        scope="30d"
        scopeLabel="Last 30 days"
        features={{ analyzers: true }}
      />,
    );

    const cards = await screen.findAllByTestId("mgmt-equipment-card");
    expect(screen.getByText(/Per-analyzer recent activity/)).toHaveTextContent(
      "Per-analyzer recent activity · sample counts in current scope (Last 30 days) · service status and next maintenance due",
    );
    expect(
      within(cards[0]).getByTestId("mgmt-equipment-service-status"),
    ).toHaveTextContent("Out of service");
    const due = within(cards[0]).getByTestId("mgmt-equipment-next-due");
    expect(due).toHaveTextContent("Next due: Calibration on 2026-12-19");
    expect(due).toHaveClass("mgmt-equipment__due--attention");
    expect(
      within(cards[0]).getByTestId("mgmt-equipment-last-maintenance"),
    ).toHaveTextContent("Last maintenance: Calibration on 2026-06-19");

    expect(
      within(cards[1]).getByTestId("mgmt-equipment-service-status"),
    ).toHaveTextContent("In service");
    expect(
      within(cards[1]).getByTestId("mgmt-equipment-next-due"),
    ).toHaveTextContent("Next due: Inspection, never done");
    expect(
      within(cards[1]).queryByTestId("mgmt-equipment-last-maintenance"),
    ).not.toBeInTheDocument();

    expect(
      within(cards[2]).queryByTestId("mgmt-equipment-service-status"),
    ).not.toBeInTheDocument();
    expect(
      within(cards[2]).queryByTestId("mgmt-equipment-next-due"),
    ).not.toBeInTheDocument();
  });

  it("renders nothing and asks for nothing without analyzers", () => {
    fetchFromOpenElisServer.mockClear();
    const { container } = renderQa(
      <EquipmentSection
        scope="30d"
        scopeLabel="Last 30 days"
        features={{ analyzers: false }}
      />,
    );

    expect(container.querySelector("[data-testid='mgmt-equipment']")).toBe(
      null,
    );
    expect(fetchFromOpenElisServer).not.toHaveBeenCalled();
  });

  it("switches from minutes to hours to days at an hour and a day", () => {
    const now = Date.parse("2026-10-12T12:00:00Z");
    const at = (minutes) => new Date(now - minutes * 60000).toISOString();

    expect(timeAgo(at(59), "en", now)).toBe("59m ago");
    expect(timeAgo(at(60), "en", now)).toBe("1h ago");
    expect(timeAgo(at(23 * 60 + 29), "en", now)).toBe("23h ago");
    expect(timeAgo(at(24 * 60), "en", now)).toBe("1d ago");
  });

  it("tags active within an hour, quiet within a day, then no activity", () => {
    const now = Date.parse("2026-10-12T12:00:00Z");
    const at = (minutes) => new Date(now - minutes * 60000).toISOString();

    expect(statusOf(at(59), now)).toBe("ACTIVE");
    expect(statusOf(at(60), now)).toBe("QUIET");
    expect(statusOf(at(24 * 60), now)).toBe("QUIET");
    expect(statusOf(at(24 * 60 + 1), now)).toBe("NO_ACTIVITY");
    expect(statusOf(null, now)).toBe("NO_ACTIVITY");
  });
});
