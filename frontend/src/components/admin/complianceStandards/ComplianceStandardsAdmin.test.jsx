import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";
import { getFromOpenElisServer } from "../../utils/Utils";

vi.mock("../../utils/Utils", async () => {
  const actual = await vi.importActual("../../utils/Utils");
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServerJsonResponse: vi.fn(),
  };
});

import { NotificationContext } from "../../layout/Layout";
import ComplianceStandardsAdmin from "./ComplianceStandardsAdmin";

const LIST = "/rest/compliance/standards";

const standardsNamed = (count) =>
  Array.from({ length: count }, (_, index) => {
    const number = String(index + 1).padStart(2, "0");
    return {
      id: String(100 + index),
      name: `Standard ${number}`,
      issuingBody: "Ministry",
      regulationNumber: `REG-${number}`,
      version: "1",
      countryRegion: "Test",
      status: "ACTIVE",
      effectiveDate: "2026-01-01",
      sampleTypes: ["Water"],
      parameterGroupCount: 0,
      linkedTestCount: 0,
    };
  });

let listRequests = [];

const renderList = ({
  standards,
  regions = [],
  sampleTypes = [],
  fails = () => false,
}) => {
  listRequests = [];
  const addNotification = vi.fn();
  getFromOpenElisServer.mockImplementation((url, callback) => {
    const { pathname, searchParams } = new URL(url, "https://lims.test");
    if (pathname === LIST) {
      listRequests.push(searchParams);
      if (fails(searchParams)) {
        callback(undefined);
        return;
      }
      const query = (searchParams.get("q") || "").toLowerCase();
      const matching = standards.filter((s) =>
        s.name.toLowerCase().includes(query),
      );
      const size = Number(searchParams.get("size"));
      const first = Number(searchParams.get("page")) * size;
      callback(matching.slice(first, first + size));
      return;
    }
    if (pathname === `${LIST}/country-regions`) {
      callback(regions);
      return;
    }
    if (pathname === `${LIST}/sample-types`) {
      callback(sampleTypes);
      return;
    }
    callback([]);
  });
  render(
    <MemoryRouter>
      <IntlProvider locale="en" messages={messages}>
        <NotificationContext.Provider
          value={{
            notificationVisible: false,
            setNotificationVisible: vi.fn(),
            addNotification,
          }}
        >
          <ComplianceStandardsAdmin />
        </NotificationContext.Provider>
      </IntlProvider>
    </MemoryRouter>,
  );
  return addNotification;
};

const loadErrorShown = (addNotification) =>
  expect(addNotification).toHaveBeenCalledWith(
    expect.objectContaining({
      kind: "error",
      message: messages["compliance.list.loadError"],
    }),
  );

const lastListRequest = () => listRequests.at(-1);

const nextPage = () => screen.getByRole("button", { name: /next page/i });

describe("Compliance Standards list: paging through the server (OGC-1682)", () => {
  it("asks the server for one page, and Next asks for the following one", async () => {
    renderList({ standards: standardsNamed(30) });

    expect(await screen.findByText("Standard 25")).toBeInTheDocument();
    expect(lastListRequest().get("page")).toBe("0");
    expect(lastListRequest().get("size")).toBe("25");
    expect(screen.queryByText("Standard 26")).toBeNull();

    fireEvent.click(nextPage());

    expect(await screen.findByText("Standard 30")).toBeInTheDocument();
    expect(lastListRequest().get("page")).toBe("1");
    expect(screen.queryByText("Standard 25")).toBeNull();
    expect(nextPage()).toBeDisabled();
  });

  it("stays on the last full page when the page after it is empty", async () => {
    renderList({ standards: standardsNamed(25) });
    await screen.findByText("Standard 25");

    fireEvent.click(nextPage());

    await waitFor(() => expect(lastListRequest().get("page")).toBe("0"));
    expect(listRequests.map((request) => request.get("page"))).toEqual([
      "0",
      "1",
      "0",
    ]);
    expect(await screen.findByText("Standard 01")).toBeInTheDocument();
    await waitFor(() => expect(nextPage()).toBeDisabled());
  });

  it("keeps the page shown and says so when the next page fails to load", async () => {
    let pageOneFails = true;
    const addNotification = renderList({
      standards: standardsNamed(30),
      fails: (request) => pageOneFails && request.get("page") === "1",
    });
    await screen.findByText("Standard 25");

    fireEvent.click(nextPage());

    await waitFor(() => loadErrorShown(addNotification));
    expect(screen.getByText("Standard 01")).toBeInTheDocument();
    expect(screen.getByText("Standard 25")).toBeInTheDocument();
    expect(screen.queryByText(messages["compliance.list.empty"])).toBeNull();
    expect(nextPage()).toBeEnabled();

    pageOneFails = false;
    fireEvent.click(nextPage());

    expect(await screen.findByText("Standard 30")).toBeInTheDocument();
    expect(lastListRequest().get("page")).toBe("1");
  });

  it("says the standards could not be loaded when the list fails, not that there are none, and Retry asks again", async () => {
    let listFails = true;
    const addNotification = renderList({
      standards: standardsNamed(3),
      fails: () => listFails,
    });

    expect(
      await screen.findByText(messages["compliance.list.loadError"], {
        exact: false,
      }),
    ).toBeInTheDocument();
    expect(screen.queryByText(messages["compliance.list.empty"])).toBeNull();
    loadErrorShown(addNotification);
    const requestsBeforeRetry = listRequests.length;

    listFails = false;
    fireEvent.click(
      screen.getByRole("button", { name: messages["common.retry"] }),
    );

    expect(await screen.findByText("Standard 03")).toBeInTheDocument();
    expect(listRequests.length).toBe(requestsBeforeRetry + 1);
    expect(
      screen.queryByText(messages["compliance.list.loadError"], {
        exact: false,
      }),
    ).toBeNull();
  });

  it("searches every standard on the server and starts again at the first page", async () => {
    renderList({ standards: standardsNamed(30) });
    await screen.findByText("Standard 25");
    fireEvent.click(nextPage());
    await screen.findByText("Standard 30");

    fireEvent.change(screen.getByRole("searchbox"), {
      target: { value: "Standard 03" },
    });

    await waitFor(() => expect(lastListRequest().get("q")).toBe("Standard 03"));
    expect(lastListRequest().get("page")).toBe("0");
    expect(await screen.findByText("Standard 03")).toBeInTheDocument();
    expect(screen.queryByText("Standard 30")).toBeNull();
  });

  it("says no standard matches when a search finds none", async () => {
    renderList({ standards: standardsNamed(3) });
    await screen.findByText("Standard 03");

    fireEvent.change(screen.getByRole("searchbox"), {
      target: { value: "Lead" },
    });

    expect(
      await screen.findByText(messages["compliance.list.noMatch"]),
    ).toBeInTheDocument();
    expect(screen.queryByText(messages["compliance.list.empty"])).toBeNull();
  });

  it("filters by status and sorts by a column on the server", async () => {
    renderList({ standards: standardsNamed(3) });
    await screen.findByText("Standard 03");

    fireEvent.change(document.getElementById("compliance-status-filter"), {
      target: { value: "DRAFT" },
    });
    await waitFor(() => expect(lastListRequest().get("status")).toBe("DRAFT"));
    expect(lastListRequest().get("page")).toBe("0");

    fireEvent.click(screen.getByText("Issuing Body"));
    await waitFor(() =>
      expect(lastListRequest().get("sortBy")).toBe("issuingBody"),
    );
    expect(lastListRequest().get("sortDir")).toBe("asc");
    expect(lastListRequest().get("status")).toBe("DRAFT");

    fireEvent.click(screen.getByText("Issuing Body"));
    await waitFor(() => expect(lastListRequest().get("sortDir")).toBe("desc"));
  });

  it("offers every region and sample type the server knows, not only those on the page", async () => {
    renderList({
      standards: standardsNamed(2),
      regions: ["Kenya", "Test"],
      sampleTypes: ["Food", "Water"],
    });
    await screen.findByText("Standard 02");

    const region = document.getElementById("compliance-region-filter");
    expect(
      await within(region).findByRole("option", { name: "Kenya" }),
    ).toBeInTheDocument();
    const sampleType = document.getElementById("compliance-sampletype-filter");
    expect(
      within(sampleType).getByRole("option", { name: "Food" }),
    ).toBeInTheDocument();

    fireEvent.change(region, { target: { value: "Kenya" } });
    await waitFor(() =>
      expect(lastListRequest().get("countryRegion")).toBe("Kenya"),
    );
    fireEvent.change(sampleType, { target: { value: "Food" } });
    await waitFor(() =>
      expect(lastListRequest().get("sampleType")).toBe("Food"),
    );
  });
});
