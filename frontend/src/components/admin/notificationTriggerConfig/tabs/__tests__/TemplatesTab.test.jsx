import React from "react";
import { vi } from "vitest";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../../../languages/en.json";
import TemplatesTab from "../TemplatesTab";

const TEMPLATES = {
  templates: [
    {
      type: "REFERRAL_OUT",
      subjectTemplate: "Sample referred out: [sampleAccessionNumber]",
      messageTemplate:
        "Sample [sampleAccessionNumber] was referred to [labName].",
      defaultSubject: "Sample referred out: [sampleAccessionNumber]",
      defaultMessage:
        "Sample [sampleAccessionNumber] was referred to [labName].",
      sampleValues: {
        sampleAccessionNumber: "DEV0126000000001",
        labName: "CPHL",
      },
      availableVariables: [
        {
          token: "sampleAccessionNumber",
          description: "Sample / specimen ID (lab number)",
        },
        { token: "labName", description: "Name of the external laboratory" },
      ],
    },
  ],
};

const calls = [];
const addNotification = vi.fn();
const REFUSED = {
  error: "fields not offered to this slot: patientFirstName",
  disallowedFields: ["patientFirstName"],
};
let putResponse = REFUSED;

vi.mock("../../../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn((url, callback) => {
    calls.push(url);
    callback(
      url === "/rest/NotificationTriggerConfig/templates" ? TEMPLATES : null,
    );
  }),
  putToOpenElisServerJsonResponse: vi.fn((url, body, callback) => {
    calls.push(`PUT ${url} ${body}`);
    callback(
      typeof putResponse === "function" ? putResponse(body) : putResponse,
    );
  }),
}));

const TEST_RESULT_TEMPLATE = {
  type: "TEST_RESULT",
  subjectTemplate: "[labName]: your results are ready",
  messageTemplate:
    "[labName]: your results are ready. Please contact your clinician or the laboratory.",
  defaultSubject: "[labName]: your results are ready",
  defaultMessage:
    "[labName]: your results are ready. Please contact your clinician or the laboratory.",
  sampleValues: { labName: "Central Public Health Laboratory" },
  availableVariables: [
    { token: "labName", description: "This laboratory's name" },
    { token: "testName", description: "Name of the test" },
  ],
};

const EXPECTED_RETURN_NOTE =
  "If [expectedReturn] is not set on the referral, it renders blank";

function renderTab() {
  render(
    <IntlProvider locale="en" messages={messages}>
      <TemplatesTab />
    </IntlProvider>,
  );
}

vi.mock("../../../../../config.json", () => ({
  default: { serverBaseUrl: "/api/OpenELIS-Global" },
}));

vi.mock("../../../../layout/Layout", () => ({
  NotificationContext: React.createContext({
    notificationVisible: false,
    setNotificationVisible: () => {},
    addNotification: (notice) => addNotification(notice),
  }),
}));

vi.mock("../../../../common/CustomNotification", () => ({
  AlertDialog: () => null,
  NotificationKinds: { success: "success", error: "error" },
}));

describe("TemplatesTab", () => {
  beforeEach(() => {
    calls.length = 0;
    addNotification.mockClear();
    putResponse = REFUSED;
  });

  it("says the template was saved, not that user information was added", async () => {
    const referral = TEMPLATES.templates;
    TEMPLATES.templates = [{ ...TEST_RESULT_TEMPLATE }];
    putResponse = (body) => ({ ...TEST_RESULT_TEMPLATE, ...JSON.parse(body) });
    try {
      renderTab();
      fireEvent.change(await screen.findByLabelText("Message Body"), {
        target: { value: "[labName]: please call us." },
      });
      fireEvent.click(screen.getByRole("button", { name: "Save Template" }));

      await waitFor(() => expect(addNotification).toHaveBeenCalled());
      const notice = addNotification.mock.calls[0][0];
      expect(notice.kind).toBe("success");
      expect(notice.message).toBe(messages["save.success"]);
      expect(notice.message).not.toMatch(/user information/i);
      expect(
        screen.getByRole("button", { name: "Save Template" }),
      ).toBeDisabled();
    } finally {
      TEMPLATES.templates = referral;
    }
  });

  it("explains a blank [expectedReturn] only on a template that offers it", async () => {
    const referral = TEMPLATES.templates;
    TEMPLATES.templates = [{ ...TEST_RESULT_TEMPLATE }];
    try {
      renderTab();
      await screen.findByLabelText("Message Body");
      expect(
        screen.queryByText(EXPECTED_RETURN_NOTE, { exact: false }),
      ).not.toBeInTheDocument();
    } finally {
      TEMPLATES.templates = referral;
    }
    cleanup();

    TEMPLATES.templates = [
      {
        ...referral[0],
        availableVariables: [
          ...referral[0].availableVariables,
          {
            token: "expectedReturn",
            description: "Expected result return date (blank if not set)",
          },
        ],
      },
    ];
    try {
      renderTab();
      expect(
        await screen.findByText(EXPECTED_RETURN_NOTE, { exact: false }),
      ).toBeInTheDocument();
    } finally {
      TEMPLATES.templates = referral;
    }
  });

  it("names the refused merge fields when a template is not saved", async () => {
    render(
      <IntlProvider locale="en" messages={messages}>
        <TemplatesTab />
      </IntlProvider>,
    );
    const body = await screen.findByLabelText("Message Body");
    fireEvent.change(body, {
      target: {
        value:
          "Sample [sampleAccessionNumber] for [patientFirstName] was referred.",
      },
    });
    fireEvent.click(screen.getByRole("button", { name: "Save Template" }));

    await waitFor(() => expect(addNotification).toHaveBeenCalled());
    const notice = addNotification.mock.calls[0][0];
    expect(notice.kind).toBe("error");
    expect(notice.message).toContain("[patientFirstName]");
    expect(
      calls.some((call) =>
        call.startsWith(
          "PUT /rest/NotificationTriggerConfig/templates/REFERRAL_OUT",
        ),
      ),
    ).toBe(true);
  });

  it("warns while the patient notice names the test or carries its result", async () => {
    const referral = TEMPLATES.templates;
    TEMPLATES.templates = [
      {
        type: "TEST_RESULT",
        subjectTemplate: "[labName]: your results are ready",
        messageTemplate: "[testName] result: [testResult]",
        defaultSubject: "[labName]: your results are ready",
        defaultMessage:
          "[labName]: your results are ready. Please contact your clinician or the laboratory.",
        sampleValues: {
          labName: "Central Public Health Laboratory",
          testName: "Malaria RDT",
          testResult: "Negative",
        },
        availableVariables: [
          { token: "labName", description: "This laboratory's name" },
        ],
      },
    ];
    try {
      render(
        <IntlProvider locale="en" messages={messages}>
          <TemplatesTab />
        </IntlProvider>,
      );
      const body = await screen.findByLabelText("Message Body");
      expect(
        screen.getByTestId("patient-notice-disclosure-warning"),
      ).toHaveTextContent("Patients may see the test or its result");

      fireEvent.click(screen.getByRole("button", { name: "Reset to Default" }));
      expect(body).toHaveValue(
        "[labName]: your results are ready. Please contact your clinician or the laboratory.",
      );
      expect(
        screen.queryByTestId("patient-notice-disclosure-warning"),
      ).not.toBeInTheDocument();

      fireEvent.change(screen.getByLabelText("Subject"), {
        target: { value: "Your [testName] result" },
      });
      expect(
        screen.getByTestId("patient-notice-disclosure-warning"),
      ).toBeInTheDocument();
    } finally {
      TEMPLATES.templates = referral;
    }
  });
});
