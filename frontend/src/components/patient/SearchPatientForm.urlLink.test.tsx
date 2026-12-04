import React from "react";
import { act, cleanup, fireEvent, render } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../languages/en.json";

/**
 * A page URL carrying a lab number or a patient id opens the search on that
 * patient. The order entry page also carries the lab number of the order it
 * opens, and loads that order's patient itself, so it turns the lab number
 * link off: following it re-selected the patient and marked a reopened order
 * as changed (OGC-1192).
 */

const { utilsMock } = vi.hoisted(() => ({
  utilsMock: {
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServer: vi.fn(),
    postToOpenElisServerJsonResponse: vi.fn(),
    postToOpenElisServerFormData: vi.fn(),
  },
}));

vi.mock("../utils/Utils", () => utilsMock);

vi.mock("../layout/contexts", () => ({
  NotificationContext: React.createContext({
    notificationVisible: false,
    setNotificationVisible: vi.fn(),
    addNotification: vi.fn(),
  }),
  ConfigurationContext: React.createContext({
    configurationProperties: {
      UseExternalPatientInfo: "false",
      ENABLE_CLIENT_REGISTRY: "false",
    },
  }),
}));

vi.mock("../common/CustomNotification", () => ({
  AlertDialog: () => <div />,
  NotificationKinds: { success: "success", error: "error", warning: "warning" },
}));

vi.mock("./photoManagement/photoAvatar/AyncAvatar", () => ({
  default: () => <span />,
}));

import SearchPatientForm from "./SearchPatientForm";

const requests = (prefix: string) =>
  utilsMock.getFromOpenElisServer.mock.calls.filter((c: any[]) =>
    String(c[0]).startsWith(prefix),
  );

const renderAt = (search: string, props: Record<string, unknown> = {}) => {
  window.history.pushState({}, "", "/order/clinical/enter" + search);
  return render(
    <IntlProvider locale="en" messages={messages}>
      <SearchPatientForm getSelectedPatient={vi.fn()} {...props} />
    </IntlProvider>,
  );
};

const answer = (url: string, response: unknown) => {
  const calls = requests(url);
  expect(calls).toHaveLength(1);
  act(() => calls[0][1](response));
};

const twoPatients = () => ({
  patientSearchResults: ["A", "B"].map((patientID) => ({
    patientID,
    firstName: patientID,
    dataSourceName: "OpenElis",
  })),
  paging: { currentPage: "1", totalPages: "1" },
});

describe("SearchPatientForm patient selection", () => {
  beforeEach(() => {
    cleanup();
    utilsMock.getFromOpenElisServer.mockReset();
  });

  afterEach(() => {
    window.history.pushState({}, "", "/");
  });

  it("searches for the lab number in the URL", () => {
    renderAt("?labNumber=DEV01260000000000316");

    const [search] = requests("/rest/patient-search-results");
    expect(search[0]).toContain("labNumber=DEV01260000000000316");
  });

  it("leaves the lab number alone when the page loads that order itself", () => {
    renderAt("?labNumber=DEV01260000000000316", { followUrlLabNumber: false });

    expect(requests("/rest/patient-search-results")).toHaveLength(0);
  });

  it("still opens the patient named by a patient id", () => {
    renderAt("?patientId=35", { followUrlLabNumber: false });

    expect(requests("/rest/patient-details?patientID=35")).toHaveLength(1);
  });

  it("hands off only B when A's photo arrives after B's", async () => {
    const getSelectedPatient = vi.fn();
    renderAt("", { getSelectedPatient });
    await act(async () => {
      fireEvent.click(document.getElementById("local_search")!);
    });
    answer("/rest/patient-search-results", twoPatients());

    fireEvent.click(document.getElementById("A")!);
    answer("/rest/patient-details?patientID=A", { patientPK: "A" });
    fireEvent.click(document.getElementById("B")!);
    answer("/rest/patient-details?patientID=B", { patientPK: "B" });
    answer("/rest/patient-photos/B/false", { data: "photo B" });
    answer("/rest/patient-photos/A/false", { data: "photo A" });

    expect(getSelectedPatient.mock.calls).toEqual([
      [{ patientPK: "B", photo: "photo B" }],
    ]);
  });

  it("ignores late details from a lab-number match after a radio selection", () => {
    const getSelectedPatient = vi.fn();
    renderAt("?labNumber=123", { getSelectedPatient });
    answer("/rest/patient-search-results", twoPatients());
    fireEvent.click(document.getElementById("B")!);
    answer("/rest/patient-details?patientID=B", { patientPK: "B" });
    answer("/rest/patient-photos/B/false", undefined);
    answer("/rest/patient-details?patientID=A", { patientPK: "A" });

    expect(requests("/rest/patient-photos/A/false")).toHaveLength(0);
    expect(getSelectedPatient.mock.calls).toEqual([
      [{ patientPK: "B", photo: "" }],
    ]);
  });

  it("ignores a patient-id link's photo after unmount", () => {
    const getSelectedPatient = vi.fn();
    const { unmount } = renderAt("?patientId=A", { getSelectedPatient });
    answer("/rest/patient-details?patientID=A", { patientPK: "A" });
    unmount();
    answer("/rest/patient-photos/A/false", { data: "photo A" });
    expect(getSelectedPatient).not.toHaveBeenCalled();
  });

  it("ignores a lab-number search that returns after unmount", () => {
    const { unmount } = renderAt("?labNumber=123");
    unmount();
    answer("/rest/patient-search-results", twoPatients());
    expect(requests("/rest/patient-details")).toHaveLength(0);
  });
});
