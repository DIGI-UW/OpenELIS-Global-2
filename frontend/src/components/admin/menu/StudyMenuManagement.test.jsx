/**
 * OGC-1418 — Study Menu Configuration saves to the endpoint the server serves
 * (the trailing-slash path answered 404, so nothing here could be saved), and
 * no longer offers the retired Validation study entries.
 */
import React from "react";
import { vi } from "vitest";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import messages from "../../../languages/en.json";
import { NotificationContext } from "../../layout/Layout";

vi.mock("../../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn((url, callback) =>
      callback({
        menu: { elementId: url.split("/").pop(), isActive: true },
        childMenus: [],
      }),
    ),
    postToOpenElisServerFullResponse: vi.fn(),
  };
});

import {
  getFromOpenElisServer,
  postToOpenElisServerFullResponse,
} from "../../utils/Utils";
import StudyMenuManagement from "./StudyMenuManagement";

describe("Study Menu Configuration (OGC-1418)", () => {
  it("saves to /rest/menu and leaves the retired Validation entries out", async () => {
    render(
      <MemoryRouter>
        <NotificationContext.Provider
          value={{
            notificationVisible: false,
            setNotificationVisible: vi.fn(),
            addNotification: vi.fn(),
          }}
        >
          <IntlProvider locale="en" messages={messages}>
            <StudyMenuManagement />
          </IntlProvider>
        </NotificationContext.Provider>
      </MemoryRouter>,
    );

    fireEvent.click(screen.getByRole("button", { name: /submit/i }));

    await waitFor(() =>
      expect(postToOpenElisServerFullResponse).toHaveBeenCalled(),
    );
    const [url, body] = postToOpenElisServerFullResponse.mock.calls[0];
    expect(url).toBe("/rest/menu");
    const ids = JSON.parse(body).map((item) => item.menu.elementId);
    expect(ids).not.toContain("menu_resultvalidation_study");
    expect(ids).not.toContain("menu_resultvalidation_virology");
    expect(
      getFromOpenElisServer.mock.calls.map(([fetched]) => fetched),
    ).not.toContain("/rest/menu/menu_resultvalidation_study");
  });
});

const entry = (elementId, displayKey, childMenus = []) => ({
  menu: { elementId, displayKey, isActive: true },
  childMenus,
});

// The report menus are all inside menu_reports_study, as on the server.
const serverTree = () => [
  entry("menu_sample_create", "banner.menu.sampleCreate"),
  entry("menu_reports_study", "banner.menu.reports.study", [
    entry("menu_reports_patients", "openreports.patientreports.title", [
      entry("menu_reports_arv", "project.ARVStudies.name"),
      entry("menu_reports_eid", "project.EIDStudy.name"),
      entry("menu_reports_vl", "project.VLStudy.name"),
      entry("menu_reports_indeterminate", "project.IndeterminateStudy.name"),
    ]),
    entry("menu_reports_indicator", "reports.label.indicator"),
    entry("menu_reports_nonconformity.study", "reports.nonConformity.menu"),
  ]),
];

const flatten = (items) =>
  items.flatMap((item) => [item.menu, ...flatten(item.childMenus)]);

const find = (items, elementId) => {
  for (const item of items) {
    const found =
      item.menu.elementId === elementId
        ? item
        : find(item.childMenus, elementId);
    if (found) {
      return found;
    }
  }
  return undefined;
};

const renderPage = () => {
  render(
    <MemoryRouter>
      <IntlProvider locale="en" messages={messages}>
        <NotificationContext.Provider
          value={{
            notificationVisible: false,
            setNotificationVisible: vi.fn(),
            addNotification: vi.fn(),
          }}
        >
          <StudyMenuManagement />
        </NotificationContext.Provider>
      </IntlProvider>
    </MemoryRouter>,
  );
  fireEvent.click(screen.getByRole("switch"));
};

const submittedMenus = () => {
  fireEvent.click(screen.getByRole("button", { name: "Submit" }));
  return flatten(JSON.parse(postToOpenElisServerFullResponse.mock.calls[0][1]));
};

describe("Study Menu Configuration entries", () => {
  beforeEach(() => {
    postToOpenElisServerFullResponse.mockReset();
    getFromOpenElisServer.mockImplementation((url, callback) =>
      callback(find(serverTree(), url.replace("/rest/menu/", ""))),
    );
  });

  it("lists every menu entry once", () => {
    renderPage();

    const ids = screen.getAllByRole("checkbox").map(({ id }) => id);

    expect(ids).toEqual([
      "menu_study_checkbox",
      ...flatten(serverTree()).map(({ elementId }) => `${elementId}_checkbox`),
    ]);
  });

  it("submits an entry that was switched off only as switched off", () => {
    renderPage();
    fireEvent.click(document.getElementById("menu_reports_arv_checkbox"));

    const arv = submittedMenus().filter(
      ({ elementId }) => elementId === "menu_reports_arv",
    );

    expect(arv.map(({ isActive }) => isActive)).toEqual([false]);
  });

  it("switches every entry off with the study menu", () => {
    renderPage();
    fireEvent.click(document.getElementById("menu_study_checkbox"));

    expect(submittedMenus().every(({ isActive }) => !isActive)).toBe(true);
  });
});
