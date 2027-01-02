import React from "react";
import { render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";
import {
  getFromOpenElisServer,
  postToOpenElisServerFullResponse,
  putToOpenElisServerFullResponse,
} from "../../utils/Utils";
import RuleConfigPanel from "./RuleConfigPanel";

vi.mock("../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerFullResponse: vi.fn(),
  putToOpenElisServerFullResponse: vi.fn(),
}));

const makeSummary = (index) => ({
  testId: `cfg-test-${index}`,
  instrumentId: `cfg-inst-${index}`,
  instrumentName: `Configured Analyzer ${index}`,
  testName: `Configured Test ${index}`,
  enabledRuleCount: 3,
  totalRuleCount: 8,
});

const makeUnconfigured = (index) => ({
  testId: `uncfg-test-${index}`,
  instrumentId: `uncfg-inst-${index}`,
  instrumentName: `Unconfigured Analyzer ${index}`,
  testName: `Unconfigured Test ${index}`,
  activeControlLotCount: 2,
});

const getUnconfiguredSectionQueries = async () => {
  const heading = await screen.findByText(
    messages["qc.ruleConfig.unconfigured.title"],
  );
  return within(heading.closest(".rule-config-unconfigured-section"));
};

const renderPanel = () =>
  render(
    <MemoryRouter>
      <IntlProvider locale="en" messages={messages}>
        <RuleConfigPanel />
      </IntlProvider>
    </MemoryRouter>,
  );

describe("RuleConfigPanel pagination clamping", () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it("clamps the unconfigured table back to page 1 when configuring the last item on page 2", async () => {
    let summaries = [];
    let unconfigured = Array.from({ length: 11 }, (_, i) =>
      makeUnconfigured(i + 1),
    );

    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/qc/ruleConfig/summaries") {
        callback(summaries);
        return;
      }
      if (url === "/rest/qc/ruleConfig/unconfigured") {
        callback(unconfigured);
      }
    });

    postToOpenElisServerFullResponse.mockImplementation(
      (_url, _payload, callback) => {
        unconfigured = unconfigured.slice(0, 10);
        summaries = [makeSummary(11)];
        callback({
          ok: true,
          json: () => Promise.resolve([]),
        });
      },
    );

    renderPanel();

    let uncfgQueries = await getUnconfiguredSectionQueries();

    // Page 1 displays items 1..10
    expect(uncfgQueries.getByText("Unconfigured Test 1")).toBeInTheDocument();
    expect(
      uncfgQueries.queryByText("Unconfigured Test 11"),
    ).not.toBeInTheDocument();

    // Navigate to page 2 (only item 11)
    await userEvent.click(
      uncfgQueries.getByRole("button", { name: "Next page" }),
    );

    expect(uncfgQueries.getByText("Unconfigured Test 11")).toBeInTheDocument();
    expect(
      uncfgQueries.queryByText("Unconfigured Test 1"),
    ).not.toBeInTheDocument();
    expect(uncfgQueries.getByText("11–11 of 11 items")).toBeInTheDocument();

    // Configure item 11 and save
    await userEvent.click(
      uncfgQueries.getByRole("button", {
        name: messages["qc.ruleConfig.unconfigured.configure"],
      }),
    );

    const modal = await screen.findByTestId("rule-config-form-modal");
    const toggle = within(modal).getByTestId("rule-toggle-1₃ₛ");
    await userEvent.click(toggle.querySelector("button") || toggle);
    await userEvent.click(within(modal).getByTestId("rule-config-save-button"));

    // After reload with 10 unconfigured items, table clamps to page 1 and shows rows
    uncfgQueries = await getUnconfiguredSectionQueries();
    await waitFor(() => {
      expect(uncfgQueries.getByText("Unconfigured Test 1")).toBeInTheDocument();
    });
    expect(uncfgQueries.getByText("Unconfigured Test 10")).toBeInTheDocument();
    expect(
      uncfgQueries.queryByText("Unconfigured Test 11"),
    ).not.toBeInTheDocument();
    expect(uncfgQueries.getByText("1–10 of 10 items")).toBeInTheDocument();
    expect(uncfgQueries.getAllByRole("combobox")[1]).toHaveValue("1");
    expect(
      uncfgQueries.getByRole("button", { name: "Previous page" }),
    ).toBeDisabled();
    expect(
      uncfgQueries.getByRole("button", { name: "Next page" }),
    ).toBeDisabled();
  });

  it("clamps the configured summaries table back to page 1 when the last item on page 2 is removed", async () => {
    let summaries = Array.from({ length: 11 }, (_, i) => makeSummary(i + 1));

    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/qc/ruleConfig/summaries") {
        callback(summaries);
        return;
      }
      if (url === "/rest/qc/ruleConfig/unconfigured") {
        callback([]);
        return;
      }
      if (url.startsWith("/rest/qc/ruleConfig?")) {
        callback([
          {
            id: "rule-cfg-11",
            ruleCode: "1₃ₛ",
            enabled: true,
            severity: "REJECTION",
          },
        ]);
      }
    });

    putToOpenElisServerFullResponse.mockImplementation(
      (_url, _payload, callback) => {
        summaries = summaries.slice(0, 10);
        callback({ ok: true });
      },
    );

    renderPanel();

    expect(await screen.findByText("Configured Test 1")).toBeInTheDocument();
    expect(screen.queryByText("Configured Test 11")).not.toBeInTheDocument();

    // Navigate to page 2 (only item 11)
    await userEvent.click(screen.getByRole("button", { name: "Next page" }));

    expect(screen.getByText("Configured Test 11")).toBeInTheDocument();
    expect(screen.queryByText("Configured Test 1")).not.toBeInTheDocument();
    expect(screen.getByText("11–11 of 11 items")).toBeInTheDocument();

    // Open Edit modal on item 11 and save, reloading with 10 items
    const row11 = screen.getByText("Configured Test 11").closest("tr");
    await userEvent.click(within(row11).getByRole("button"));
    await userEvent.click(await screen.findByText(messages["button.edit"]));

    const modal = await screen.findByTestId("rule-config-form-modal");
    const toggle = await within(modal).findByTestId("rule-toggle-1₃ₛ");
    await userEvent.click(toggle.querySelector("button") || toggle);
    await userEvent.click(within(modal).getByTestId("rule-config-save-button"));

    // After reload with 10 configured summaries, table clamps to page 1 and shows rows
    await waitFor(() => {
      expect(screen.getByText("Configured Test 1")).toBeInTheDocument();
    });
    expect(screen.getByText("Configured Test 10")).toBeInTheDocument();
    expect(screen.queryByText("Configured Test 11")).not.toBeInTheDocument();
    expect(
      screen.queryByText(messages["qc.ruleConfig.table.empty"]),
    ).not.toBeInTheDocument();
    expect(screen.getByText("1–10 of 10 items")).toBeInTheDocument();
    expect(screen.getAllByRole("combobox")[1]).toHaveValue("1");
    expect(
      screen.getByRole("button", { name: "Previous page" }),
    ).toBeDisabled();
    expect(screen.getByRole("button", { name: "Next page" })).toBeDisabled();
  });

  it("clamps to the new last valid page (page 2) when shrinking from 3 pages to 2 pages", async () => {
    let summaries = [];
    let unconfigured = Array.from({ length: 21 }, (_, i) =>
      makeUnconfigured(i + 1),
    );

    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/qc/ruleConfig/summaries") {
        callback(summaries);
        return;
      }
      if (url === "/rest/qc/ruleConfig/unconfigured") {
        callback(unconfigured);
      }
    });

    postToOpenElisServerFullResponse.mockImplementation(
      (_url, _payload, callback) => {
        unconfigured = unconfigured.slice(0, 15);
        summaries = [makeSummary(21)];
        callback({
          ok: true,
          json: () => Promise.resolve([]),
        });
      },
    );

    renderPanel();

    let uncfgQueries = await getUnconfiguredSectionQueries();

    // Navigate to page 3 (item 21)
    await userEvent.click(
      uncfgQueries.getByRole("button", { name: "Next page" }),
    );
    await userEvent.click(
      uncfgQueries.getByRole("button", { name: "Next page" }),
    );
    expect(uncfgQueries.getByText("Unconfigured Test 21")).toBeInTheDocument();

    // Configure item 21 and save -> list shrinks to 15 items (2 pages)
    await userEvent.click(
      uncfgQueries.getByRole("button", {
        name: messages["qc.ruleConfig.unconfigured.configure"],
      }),
    );
    const modal = await screen.findByTestId("rule-config-form-modal");
    const toggle = within(modal).getByTestId("rule-toggle-1₃ₛ");
    await userEvent.click(toggle.querySelector("button") || toggle);
    await userEvent.click(within(modal).getByTestId("rule-config-save-button"));

    // Clamps to page 2 (items 11..15)
    uncfgQueries = await getUnconfiguredSectionQueries();
    await waitFor(() => {
      expect(
        uncfgQueries.getByText("Unconfigured Test 11"),
      ).toBeInTheDocument();
    });
    expect(uncfgQueries.getByText("Unconfigured Test 15")).toBeInTheDocument();
    expect(
      uncfgQueries.queryByText("Unconfigured Test 10"),
    ).not.toBeInTheDocument();
    expect(uncfgQueries.getByText("11–15 of 15 items")).toBeInTheDocument();
    expect(uncfgQueries.getAllByRole("combobox")[1]).toHaveValue("2");
    expect(
      uncfgQueries.getByRole("button", { name: "Previous page" }),
    ).toBeEnabled();
    expect(
      uncfgQueries.getByRole("button", { name: "Next page" }),
    ).toBeDisabled();
  });
});
