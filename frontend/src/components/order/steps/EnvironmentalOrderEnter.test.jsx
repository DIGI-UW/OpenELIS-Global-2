import React from "react";
import { render } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";

const { orderContextValue, requesterSectionProps } = vi.hoisted(() => ({
  orderContextValue: {
    orderData: {
      sampleOrderItems: {
        environmentalFields: { workflowType: "environmental" },
      },
    },
    setOrderData: vi.fn(),
    seedOrderData: vi.fn(),
    samples: [],
    setSamples: vi.fn(),
    labNumber: "",
    saveOrder: vi.fn(),
    fieldErrors: {},
    markStepComplete: vi.fn(),
    isReadOnly: false,
    isEditMode: false,
    resetOrder: vi.fn(),
  },
  requesterSectionProps: vi.fn(),
}));

const currentLocation = { pathname: "/order/environmental/enter", search: "" };
vi.mock("react-router-dom", () => ({
  useHistory: () => ({ push: vi.fn(), replace: vi.fn() }),
  useLocation: () => currentLocation,
}));

vi.mock("../OrderContext", () => ({
  useOrderContext: () => orderContextValue,
}));

vi.mock("../../layout/Layout", () => ({
  NotificationContext: React.createContext({
    notificationVisible: false,
    setNotificationVisible: vi.fn(),
    addNotification: vi.fn(),
  }),
}));

vi.mock("../../common/CustomNotification", () => ({
  AlertDialog: () => null,
  NotificationKinds: { error: "error", success: "success" },
}));

vi.mock("../useExternalOrder", () => ({
  useExternalOrder: () => ({
    loaded: false,
    holdsForm: false,
    labNo: null,
    awaitingSpecimen: [],
  }),
}));

vi.mock("../OrderWorkflowLayout", () => ({
  default: (props) => <div>{props.children}</div>,
}));
vi.mock("../SaveFailureNotice", () => ({
  default: () => null,
  saveFailureMessage: () => "",
}));
vi.mock("../SaveRequirementsNotice", () => ({ default: () => null }));
vi.mock("../../nonconform/common/InlineNceForm", () => ({
  default: () => null,
}));
vi.mock("./sections/LabNumberField", () => ({ default: () => null }));
vi.mock("./sections/ExternalOrderSection", () => ({ default: () => null }));
vi.mock("./sections/OrderAttachmentsSection", () => ({ default: () => null }));
vi.mock("./sections/VectorSection", () => ({ default: () => null }));
vi.mock("./sections/CollectionConditionsSection", () => ({
  default: () => null,
}));
vi.mock("./sections/ProgramSection", () => ({ default: () => null }));
vi.mock("./sections/SampleTestSection", () => ({ default: () => null }));
vi.mock("./sections/MicroOrderPreview", () => ({
  default: () => null,
  MicroSampleCaseNote: () => null,
  useMicroOrderPreview: () => ({}),
}));
vi.mock("./sections/ComplianceStandardsSection", () => ({
  default: () => null,
  selectedStandardIds: () => [],
}));
vi.mock("./sections/EnvironmentalOrderBranch", () => ({
  default: () => null,
  orderBranchOf: () => "TEST_DRIVEN",
  REGULATION_DRIVEN: "REGULATION_DRIVEN",
}));
vi.mock("./sections/RequesterSection", () => ({
  default: (props) => {
    requesterSectionProps(props);
    return null;
  },
}));

import EnvironmentalOrderEnter from "./EnvironmentalOrderEnter";

const renderStep = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <EnvironmentalOrderEnter />
    </IntlProvider>,
  );

// OGC-1239 review: the step mounts after an addressed order has loaded, and the
// remembered site and requester went onto an existing order with no
// requesting organization (DEV01260000000000086 showed Outpatient Clinic).
describe("EnvironmentalOrderEnter and the remembered site and requester", () => {
  beforeEach(() => {
    requesterSectionProps.mockClear();
  });

  afterEach(() => {
    currentLocation.search = "";
  });

  it("leaves an existing order's requesting organization as it was saved", () => {
    currentLocation.search = "?order=DEV01260000000000086";
    renderStep();

    expect(requesterSectionProps).toHaveBeenLastCalledWith(
      expect.objectContaining({ restoreRemembered: false }),
    );
  });

  it("offers the remembered site and requester to a new order", () => {
    renderStep();

    expect(requesterSectionProps).toHaveBeenLastCalledWith(
      expect.objectContaining({ restoreRemembered: true }),
    );
  });
});
