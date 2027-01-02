import React from "react";
import { act, cleanup, fireEvent, render } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../languages/en.json";

/**
 * The search criteria are URL-encoded, so characters such as &, #, + and % are
 * searched for instead of changing the request (#6145).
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

const renderForm = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <SearchPatientForm getSelectedPatient={vi.fn()} />
    </IntlProvider>,
  );

const type = (id: string, value: string) =>
  fireEvent.change(document.getElementById(id)!, { target: { value } });

const search = () =>
  act(async () => {
    fireEvent.click(document.getElementById("local_search")!);
    await new Promise((resolve) => setTimeout(resolve, 0));
  });

/** The parameters of the last search, read the way the server reads them. */
const searchedFor = () => {
  const url = utilsMock.getFromOpenElisServer.mock.calls
    .map((call: unknown[]) => String(call[0]))
    .filter((url: string) => url.startsWith("/rest/patient-search-results"))
    .at(-1)!;
  return Object.fromEntries(new URL(url, "http://localhost").searchParams);
};

describe("SearchPatientForm special characters", () => {
  beforeEach(() => {
    cleanup();
    utilsMock.getFromOpenElisServer.mockReset();
  });

  afterEach(() => {
    window.history.pushState({}, "", "/");
  });

  it.each(["TEST-002&x", "TEST-002#x", "TEST-002%41", "TEST+002"])(
    "searches for the patient id %s exactly as it was typed",
    async (patientId) => {
      renderForm();
      type("patientId", patientId);
      await search();

      expect(searchedFor()).toMatchObject({
        STNumber: patientId,
        subjectNumber: patientId,
        nationalID: patientId,
      });
    },
  );

  it("keeps the first name when the last name contains #", async () => {
    renderForm();
    type("lastName", "A&B#2");
    type("firstName", "C&D");
    await search();

    expect(searchedFor()).toMatchObject({
      lastName: "A&B#2",
      firstName: "C&D",
    });
  });

  it("keeps the special characters of a lab number from the page link", () => {
    window.history.pushState({}, "", "/patient?labNumber=A%23B%261");
    renderForm();

    expect(searchedFor()).toMatchObject({ labNumber: "A#B&1" });
  });
});
