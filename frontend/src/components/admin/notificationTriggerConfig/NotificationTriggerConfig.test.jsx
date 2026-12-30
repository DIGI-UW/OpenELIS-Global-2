// ========== MOCKS (before imports) ==========
const mockHistory = { push: vi.fn(), replace: vi.fn() };
let mockTab = "lists";

vi.mock("react-router-dom", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    useHistory: () => mockHistory,
    useParams: () => ({ tab: mockTab }),
    Redirect: ({ to }) => <div data-testid="redirect">{to}</div>,
  };
});

vi.mock("../../layout/Layout", () => ({
  NotificationContext: React.createContext({ notificationVisible: false }),
}));
vi.mock("../../common/CustomNotification", () => ({ AlertDialog: () => null }));
vi.mock("../../common/PageBreadCrumb", () => ({ default: () => null }));
vi.mock("./tabs/TriggersTab", () => ({
  default: () => <div data-testid="tab-triggers" />,
}));
vi.mock("./tabs/TemplatesTab", () => ({
  default: () => <div data-testid="tab-templates" />,
}));
vi.mock("./tabs/ChannelsTab", () => ({
  default: () => <div data-testid="tab-channels" />,
}));
vi.mock("./tabs/DistributionListsTab", () => ({
  default: () => <div data-testid="tab-lists" />,
}));
vi.mock("./tabs/DeliverySettingsTab", () => ({
  default: () => <div data-testid="tab-delivery" />,
}));

// ========== IMPORTS ==========
import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import NotificationTriggerConfig from "./NotificationTriggerConfig";
import messages from "../../../languages/en.json";

const renderPage = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <NotificationTriggerConfig />
    </IntlProvider>,
  );

beforeEach(() => vi.clearAllMocks());

describe("NotificationTriggerConfig tabs", () => {
  it("opens Distribution Lists on its own route (OGC-1506 FR-B7)", () => {
    mockTab = "lists";
    renderPage();

    expect(screen.getByTestId("tab-lists")).toBeInTheDocument();
    expect(
      screen.getByRole("tab", {
        name: messages["sidenav.label.admin.notifications.lists"],
      }),
    ).toHaveAttribute("aria-selected", "true");
    expect(mockHistory.replace).not.toHaveBeenCalled();
  });

  it("keeps Delivery Settings on its route after the new tab", () => {
    mockTab = "delivery";
    renderPage();

    expect(screen.getByTestId("tab-delivery")).toBeInTheDocument();
    expect(screen.queryByTestId("tab-lists")).toBeNull();
  });

  it("routes the Distribution Lists tab click to its URL", () => {
    mockTab = "triggers";
    renderPage();

    fireEvent.click(
      screen.getByRole("tab", {
        name: messages["sidenav.label.admin.notifications.lists"],
      }),
    );

    expect(mockHistory.push).toHaveBeenCalledWith(
      "/MasterListsPage/notificationTriggerConfig/lists",
    );
  });
});
