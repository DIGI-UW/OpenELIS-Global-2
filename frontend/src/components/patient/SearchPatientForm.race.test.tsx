import React from "react";
import {
  act,
  cleanup,
  fireEvent,
  render,
  screen,
} from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../languages/en.json";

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
  NotificationKinds: {
    success: "success",
    error: "error",
    warning: "warning",
  },
}));

vi.mock("./photoManagement/photoAvatar/AyncAvatar", () => ({
  default: () => <span />,
}));

import SearchPatientForm from "./SearchPatientForm";

const PATIENTS = [
  {
    patientID: "101",
    patientPK: "101",
    firstName: "Alice",
    lastName: "Patient",
    gender: "F",
    dob: "01/02/1980",
    dataSourceName: "OpenElis",
  },
  {
    patientID: "202",
    patientPK: "202",
    firstName: "Bob",
    lastName: "Patient",
    gender: "M",
    dob: "03/04/1990",
    dataSourceName: "OpenElis",
  },
];

const RESULTS = {
  paging: { currentPage: "1", totalPages: "1" },
  patientSearchResults: PATIENTS,
};

type PendingRequest = {
  url: string;
  callback: (response: any) => void;
};

let pendingRequests: PendingRequest[] = [];

const respondToRequest = (urlPart: string, response: any) => {
  const index = pendingRequests.findIndex((request) =>
    request.url.includes(urlPart),
  );

  if (index === -1) {
    throw new Error(`No pending request found for ${urlPart}`);
  }

  const [request] = pendingRequests.splice(index, 1);
  request.callback(response);
};

const renderSearch = (getSelectedPatient = vi.fn()) => {
  window.history.pushState({}, "", "/patient");

  render(
    <IntlProvider locale="en" messages={messages}>
      <SearchPatientForm
        getSelectedPatient={getSelectedPatient}
        followUrlLabNumber={false}
      />
    </IntlProvider>,
  );

  return getSelectedPatient;
};

describe("SearchPatientForm patient selection race conditions", () => {
  beforeEach(() => {
    cleanup();
    pendingRequests = [];
    utilsMock.getFromOpenElisServer.mockReset();

    utilsMock.getFromOpenElisServer.mockImplementation(
      (url: string, callback: (response: any) => void) => {
        if (url.startsWith("/rest/patient-search-results")) {
          callback(RESULTS);
          return;
        }

        pendingRequests.push({ url, callback });
      },
    );
  });

  it("does not select an older patient-details response", async () => {
    const getSelectedPatient = renderSearch();

    await act(async () => {
      fireEvent.click(document.getElementById("local_search")!);
    });

    expect(screen.getByText("Alice")).toBeInTheDocument();
    expect(screen.getByText("Bob")).toBeInTheDocument();

    await act(async () => {
      fireEvent.click(document.getElementById("101")!);
      fireEvent.click(document.getElementById("202")!);
    });

    await act(async () => {
      respondToRequest("/rest/patient-details?patientID=202", {
        patientID: "202",
        patientPK: "202",
        firstName: "Bob",
        lastName: "Patient",
      });
    });

    await act(async () => {
      respondToRequest("/rest/patient-details?patientID=101", {
        patientID: "101",
        patientPK: "101",
        firstName: "Alice",
        lastName: "Patient",
      });
    });

    await act(async () => {
      respondToRequest("/rest/patient-photos/202/false", {
        data: "bob-photo",
      });
    });
    expect(
      pendingRequests.some((request) =>
        request.url.includes("/rest/patient-photos/101/false"),
      ),
    ).toBe(false);

    expect(getSelectedPatient).toHaveBeenCalledTimes(1);
    expect(getSelectedPatient).toHaveBeenLastCalledWith(
      expect.objectContaining({
        patientID: "202",
        firstName: "Bob",
        photo: "bob-photo",
      }),
    );
  });
  it("does not select an older patient-photo response", async () => {
    const getSelectedPatient = renderSearch();

    await act(async () => {
      fireEvent.click(document.getElementById("local_search")!);
    });

    await act(async () => {
      fireEvent.click(document.getElementById("101")!);
    });

    await act(async () => {
      respondToRequest("/rest/patient-details?patientID=101", {
        patientID: "101",
        patientPK: "101",
        firstName: "Alice",
        lastName: "Patient",
      });
    });

    await act(async () => {
      fireEvent.click(document.getElementById("202")!);
    });

    await act(async () => {
      respondToRequest("/rest/patient-details?patientID=202", {
        patientID: "202",
        patientPK: "202",
        firstName: "Bob",
        lastName: "Patient",
      });
    });

    await act(async () => {
      respondToRequest("/rest/patient-photos/202/false", {
        data: "bob-photo",
      });
    });

    await act(async () => {
      respondToRequest("/rest/patient-photos/101/false", {
        data: "alice-photo",
      });
    });

    expect(getSelectedPatient).toHaveBeenCalledTimes(1);
    expect(getSelectedPatient).toHaveBeenLastCalledWith(
      expect.objectContaining({
        patientID: "202",
        firstName: "Bob",
      }),
    );
  });
  it("does not select a patient after the search is cleared", async () => {
    const getSelectedPatient = renderSearch();

    await act(async () => {
      fireEvent.click(document.getElementById("local_search")!);
    });

    await act(async () => {
      fireEvent.click(document.getElementById("101")!);
    });

    expect(
      pendingRequests.some((request) =>
        request.url.includes("/rest/patient-details?patientID=101"),
      ),
    ).toBe(true);

    await act(async () => {
      fireEvent.click(document.getElementById("clear_search")!);
    });

    await act(async () => {
      respondToRequest("/rest/patient-details?patientID=101", {
        patientID: "101",
        patientPK: "101",
        firstName: "Alice",
        lastName: "Patient",
      });
    });

    expect(
      pendingRequests.some((request) =>
        request.url.includes("/rest/patient-photos/101/false"),
      ),
    ).toBe(false);

    expect(getSelectedPatient).not.toHaveBeenCalled();
  });
  it("does not select a patient after a new search is started", async () => {
    const getSelectedPatient = renderSearch();

    await act(async () => {
      fireEvent.click(document.getElementById("local_search")!);
    });

    await act(async () => {
      fireEvent.click(document.getElementById("101")!);
    });

    expect(
      pendingRequests.some((request) =>
        request.url.includes("/rest/patient-details?patientID=101"),
      ),
    ).toBe(true);

    await act(async () => {
      fireEvent.click(document.getElementById("local_search")!);
    });

    await act(async () => {
      respondToRequest("/rest/patient-details?patientID=101", {
        patientID: "101",
        patientPK: "101",
        firstName: "Alice",
        lastName: "Patient",
      });
    });

    expect(
      pendingRequests.some((request) =>
        request.url.includes("/rest/patient-photos/101/false"),
      ),
    ).toBe(false);

    expect(getSelectedPatient).not.toHaveBeenCalled();
  });
  it("does not select a patient when the form unmounts while details are loading", async () => {
    const getSelectedPatient = vi.fn();

    window.history.pushState({}, "", "/patient");

    const { unmount } = render(
      <IntlProvider locale="en" messages={messages}>
        <SearchPatientForm
          getSelectedPatient={getSelectedPatient}
          followUrlLabNumber={false}
        />
      </IntlProvider>,
    );

    await act(async () => {
      fireEvent.click(document.getElementById("local_search")!);
    });

    await act(async () => {
      fireEvent.click(document.getElementById("101")!);
    });

    expect(
      pendingRequests.some((request) =>
        request.url.includes("/rest/patient-details"),
      ),
    ).toBe(true);

    unmount();

    await act(async () => {
      respondToRequest("/rest/patient-details", PATIENTS[0]);
    });
    expect(
      pendingRequests.some((request) =>
        request.url.includes("/rest/patient-photos"),
      ),
    ).toBe(false);

    expect(getSelectedPatient).not.toHaveBeenCalled();
  });

  afterEach(() => {
    window.history.pushState({}, "", "/");
  });
});
