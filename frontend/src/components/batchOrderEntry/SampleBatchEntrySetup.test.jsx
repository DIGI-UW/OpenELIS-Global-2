import React from "react";
import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { BrowserRouter } from "react-router-dom";
import { IntlProvider } from "react-intl";
import messages from "../../languages/en.json";
import { ConfigurationContext, NotificationContext } from "../layout/Layout";
import SampleBatchEntrySetup from "./SampleBatchEntrySetup";
import {
  getFromOpenElisServer,
  postToOpenElisServerFullResponse,
} from "../utils/Utils";

vi.mock("../utils/Utils", async (importOriginal) => ({
  ...(await importOriginal()),
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerFullResponse: vi.fn(),
}));

const renderSetup = () =>
  render(
    <BrowserRouter>
      <IntlProvider locale="en" messages={messages}>
        <ConfigurationContext.Provider
          value={{
            configurationProperties: {
              currentDateAsText: "01/01/2026",
              currentTimeAsText: "10:00",
            },
          }}
        >
          <NotificationContext.Provider
            value={{
              notificationVisible: false,
              setNotificationVisible: vi.fn(),
              addNotification: vi.fn(),
            }}
          >
            <SampleBatchEntrySetup />
          </NotificationContext.Provider>
        </ConfigurationContext.Provider>
      </IntlProvider>
    </BrowserRouter>,
  );

const box = (name) => screen.getByLabelText(name);
const next = () => screen.getByTestId("next-button-BatchOrderEntry");

async function chooseEidWithMethod(user) {
  await user.selectOptions(screen.getByLabelText(/Form:/), "EID");
  await user.selectOptions(screen.getByLabelText("Methods"), "Pre-Printed");
}

async function postedForm(user) {
  await user.click(next());
  const [, body] = postToOpenElisServerFullResponse.mock.calls[0];
  return JSON.parse(body);
}

describe("SampleBatchEntrySetup EID form", () => {
  beforeEach(() => {
    window.scrollTo = vi.fn();
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation((endpoint, callback) => {
      if (endpoint === "/rest/SamplePatientEntry") {
        callback({ sampleOrderItems: { referringSiteList: [] } });
      } else {
        callback([]);
      }
    });
    postToOpenElisServerFullResponse.mockReset();
  });

  test("ticking a specimen does not select the DNA PCR test", async () => {
    const user = userEvent.setup();
    renderSetup();
    await chooseEidWithMethod(user);

    await user.click(box("Dry Tube"));
    await user.click(box("Dry Blood Spot"));

    expect(box("DNA PCR")).not.toBeChecked();
    expect(next()).toBeDisabled();
  });

  test("each box sets only its own flag and DNA PCR alone selects the test", async () => {
    const user = userEvent.setup();
    renderSetup();
    await chooseEidWithMethod(user);

    await user.click(box("Dry Tube"));
    await user.click(box("DNA PCR"));
    const form = await postedForm(user);

    expect(form._ProjectDataEID).toMatchObject({
      dryTubeTaken: true,
      dnaPCR: true,
    });
    expect(form._ProjectDataEID.dbsTaken).toBeFalsy();
    expect(form.tests.map((t) => t.value)).toEqual(["DNA PCR"]);
  });

  test("unticking a specimen keeps the DNA PCR test selected", async () => {
    const user = userEvent.setup();
    renderSetup();
    await chooseEidWithMethod(user);

    await user.click(box("Dry Tube"));
    await user.click(box("DNA PCR"));
    await user.click(box("Dry Tube"));

    expect(next()).toBeEnabled();
    const form = await postedForm(user);
    expect(form._ProjectDataEID).toMatchObject({
      dryTubeTaken: false,
      dnaPCR: true,
    });
    expect(form.tests.map((t) => t.value)).toEqual(["DNA PCR"]);
  });

  test("unticking DNA PCR clears the test", async () => {
    const user = userEvent.setup();
    renderSetup();
    await chooseEidWithMethod(user);

    await user.click(box("DNA PCR"));
    await user.click(box("Dry Blood Spot"));
    await user.click(box("DNA PCR"));

    expect(next()).toBeDisabled();
  });
});

describe("SampleBatchEntrySetup time validation and site/department guards", () => {
  beforeEach(() => {
    window.scrollTo = vi.fn();
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation((endpoint, callback) => {
      if (endpoint === "/rest/SamplePatientEntry") {
        callback({ sampleOrderItems: { referringSiteList: [] } });
      } else {
        callback([]);
      }
    });
    postToOpenElisServerFullResponse.mockReset();
  });

  test("rejects invalid Current Time and Reception Time and blocks submission", async () => {
    const user = userEvent.setup();
    renderSetup();
    await chooseEidWithMethod(user);
    await user.click(box("DNA PCR"));
    expect(next()).toBeEnabled();

    const currentTimeInput = document.getElementById("order_CurrentTime");
    const receptionTimeInput = document.getElementById("order_ReceptionTime");

    await user.clear(currentTimeInput);
    await user.type(currentTimeInput, "12:ss");
    expect(screen.getByText(messages["sample.time.invalid"])).toBeVisible();
    expect(next()).toBeDisabled();

    await user.clear(currentTimeInput);
    await user.type(currentTimeInput, "09:30");
    expect(
      screen.queryByText(messages["sample.time.invalid"]),
    ).not.toBeInTheDocument();
    expect(next()).toBeEnabled();

    await user.clear(receptionTimeInput);
    await user.type(receptionTimeInput, "25:10");
    expect(screen.getByText(messages["sample.time.invalid"])).toBeVisible();
    expect(next()).toBeDisabled();

    await user.clear(receptionTimeInput);
    await user.type(receptionTimeInput, "14:45");
    expect(next()).toBeEnabled();

    const form = await postedForm(user);
    expect(form.currentTime).toBe("09:30");
    expect(form.sampleOrderItems.receivedTime).toBe("14:45");
  });

  test("does not throw when selecting the blank department option", async () => {
    const user = userEvent.setup();
    renderSetup();
    await chooseEidWithMethod(user);

    const deptSelect = document.getElementById("requesterDepartmentId");
    await user.selectOptions(deptSelect, "");
    expect(deptSelect).toHaveValue("");
  });
});

describe("SampleBatchEntrySetup viral load form", () => {
  beforeEach(() => {
    window.scrollTo = vi.fn();
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation((endpoint, callback) => {
      if (endpoint === "/rest/SamplePatientEntry") {
        callback({ sampleOrderItems: { referringSiteList: [] } });
      } else {
        callback([]);
      }
    });
    postToOpenElisServerFullResponse.mockReset();
  });

  test("ticking a specimen does not select the viral load test", async () => {
    const user = userEvent.setup();
    renderSetup();
    await user.selectOptions(screen.getByLabelText(/Form:/), "viralLoad");
    await user.selectOptions(screen.getByLabelText("Methods"), "Pre-Printed");

    await user.click(box("Dry Tube"));

    expect(next()).toBeDisabled();
  });
});

describe("SampleBatchEntrySetup site", () => {
  beforeEach(() => {
    window.scrollTo = vi.fn();
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation((endpoint, callback) => {
      if (endpoint === "/rest/SamplePatientEntry") {
        callback({
          sampleOrderItems: {
            referringSiteList: [{ id: "3", value: "Kampala Clinic" }],
          },
        });
      } else if (endpoint.endsWith("refferingSiteId=3")) {
        callback([{ id: "31", value: "Pediatrics" }]);
      } else {
        callback([]);
      }
    });
    postToOpenElisServerFullResponse.mockReset();
  });

  const chooseSite = async (user) => {
    renderSetup();
    await chooseEidWithMethod(user);
    await user.click(box("DNA PCR"));
    await user.type(document.getElementById("siteName"), "kam");
    await user.click(screen.getByText("Kampala Clinic"));
    await user.selectOptions(
      document.getElementById("requesterDepartmentId"),
      "Pediatrics",
    );
  };

  test("sends the site and department that were chosen", async () => {
    const user = userEvent.setup();
    await chooseSite(user);

    expect(await postedForm(user)).toMatchObject({
      facilityID: "3",
      sampleOrderItems: {
        referringSiteId: "3",
        referringSiteName: "Kampala Clinic",
        referringSiteDepartmentId: "31",
      },
    });
  });

  test("sends no site after the chosen one is cleared", async () => {
    const user = userEvent.setup();
    await chooseSite(user);
    await user.clear(document.getElementById("siteName"));

    expect(await postedForm(user)).toMatchObject({
      facilityID: "",
      sampleOrderItems: {
        referringSiteId: "",
        referringSiteName: "",
        referringSiteDepartmentId: "",
        referringSiteDepartmentName: "",
      },
    });
  });

  test("shows no department while the list for the cleared site loads", async () => {
    const user = userEvent.setup();
    await chooseSite(user);
    getFromOpenElisServer.mockImplementation(() => {});
    await user.clear(document.getElementById("siteName"));

    expect(document.getElementById("requesterDepartmentId")).toHaveValue("");
  });

  const departmentNames = () =>
    Array.from(document.getElementById("requesterDepartmentId").options).map(
      (option) => option.textContent,
    );

  test("offers no department of the cleared site", async () => {
    const user = userEvent.setup();
    await chooseSite(user);
    getFromOpenElisServer.mockImplementation(() => {});
    await user.clear(document.getElementById("siteName"));

    expect(departmentNames()).not.toContain("Pediatrics");
  });

  test("ignores the departments of a site that was cleared before they arrived", async () => {
    const user = userEvent.setup();
    const standard = getFromOpenElisServer.getMockImplementation();
    let sendDepartments;
    getFromOpenElisServer.mockImplementation((endpoint, callback) => {
      if (endpoint.endsWith("refferingSiteId=3")) {
        sendDepartments = () => callback([{ id: "31", value: "Pediatrics" }]);
      } else {
        standard(endpoint, callback);
      }
    });
    renderSetup();
    await chooseEidWithMethod(user);
    await user.type(document.getElementById("siteName"), "kam");
    await user.click(screen.getByText("Kampala Clinic"));
    await user.clear(document.getElementById("siteName"));
    act(() => sendDepartments());

    expect(departmentNames()).not.toContain("Pediatrics");
  });
});
