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
        environmentalFields: { workflowType: "vector" },
      },
    },
    setOrderData: vi.fn(),
    seedOrderData: vi.fn(),
    samples: [],
    setSamples: vi.fn(),
    labNumber: "",
    saveOrderEntry: vi.fn(),
    fieldErrors: {},
    markStepComplete: vi.fn(),
    isReadOnly: false,
    isEditMode: false,
    resetOrder: vi.fn(),
  },
  requesterSectionProps: vi.fn(),
}));

const currentLocation = { pathname: "/order/vector/enter", search: "" };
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
vi.mock("./sections/ProgramSection", () => ({ default: () => null }));
vi.mock("./sections/SampleTestSection", () => ({ default: () => null }));
vi.mock("./sections/TrapConfigurationSection", () => ({
  default: () => null,
}));
vi.mock("./sections/RequesterSection", () => ({
  default: (props) => {
    requesterSectionProps(props);
    return null;
  },
}));

import VectorOrderEnter from "./VectorOrderEnter";

const renderStep = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <VectorOrderEnter />
    </IntlProvider>,
  );

// OGC-1753 review round 4: a saved vector order with a requestor and no site
// took the remembered site and requestor, and Save renamed its requestor
// (DEV01260000000001116, person 929).
describe("VectorOrderEnter and the remembered site and requester", () => {
  beforeEach(() => {
    requesterSectionProps.mockClear();
  });

  afterEach(() => {
    currentLocation.search = "";
    delete currentLocation.state;
    delete orderContextValue.orderSession;
  });

  it("leaves an unsaved vector order's requester as it was on the way back from another step", () => {
    orderContextValue.orderSession = "vector-session-1";
    currentLocation.state = { orderSession: "vector-session-1" };
    renderStep();

    expect(requesterSectionProps).toHaveBeenLastCalledWith(
      expect.objectContaining({ restoreRemembered: false }),
    );
  });

  it("leaves a saved vector order's site and requestor as they were saved", () => {
    currentLocation.search = "?order=DEV01260000000001116";
    renderStep();

    expect(requesterSectionProps).toHaveBeenLastCalledWith(
      expect.objectContaining({ restoreRemembered: false }),
    );
  });

  it("offers the remembered site and requester to a new vector order", () => {
    renderStep();

    expect(requesterSectionProps).toHaveBeenLastCalledWith(
      expect.objectContaining({ restoreRemembered: true }),
    );
  });
});
