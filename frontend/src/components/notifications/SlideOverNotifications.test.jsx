import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import { IntlProvider } from "react-intl";
import messages from "../../languages/en.json";
import { NotificationContext } from "../layout/Layout";
import { useNotificationList } from "../layout/notificationList";
import { AlertDialog } from "../common/CustomNotification";
import SlideOverNotifications from "./SlideOverNotifications";
import { getFromOpenElisServerV2 } from "../utils/Utils";

vi.mock("../utils/Utils", async (importOriginal) => ({
  ...(await importOriginal()),
  getFromOpenElisServerV2: vi.fn(),
}));

vi.mock("../../serviceWorkerRegistration", () => ({
  getServiceWorkerUrl: () => "/service-worker.js",
}));

const ENDPOINT = "https://push.example.org/abc";

const serviceWorker = (registration) => {
  Object.defineProperty(window.navigator, "serviceWorker", {
    configurable: true,
    value: {
      ready: registration
        ? Promise.resolve(registration)
        : new Promise(() => {}),
      getRegistration: () => Promise.resolve(registration),
    },
  });
};

const browserSubscription = (endpoint) =>
  serviceWorker({
    pushManager: {
      getSubscription: () => Promise.resolve(endpoint ? { endpoint } : null),
    },
  });

const renderPanel = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <NotificationContext.Provider
        value={{
          notificationVisible: false,
          addNotification: vi.fn(),
          setNotificationVisible: vi.fn(),
        }}
      >
        <SlideOverNotifications
          loading={false}
          notifications={[]}
          showRead={false}
          markNotificationAsRead={vi.fn()}
          getNotifications={vi.fn()}
          setShowRead={vi.fn()}
          markAllNotificationsAsRead={vi.fn()}
        />
      </NotificationContext.Provider>
    </IntlProvider>,
  );

const renderPanelWithPageToast = ({ pageDialog = true } = {}) => {
  const Harness = () => {
    const notificationList = useNotificationList();
    const [notificationVisible, setNotificationVisible] = React.useState(false);

    return (
      <NotificationContext.Provider
        value={{
          ...notificationList,
          notificationVisible,
          setNotificationVisible,
        }}
      >
        {pageDialog && notificationVisible && <AlertDialog />}
        <SlideOverNotifications
          loading={false}
          notifications={[]}
          showRead={false}
          markNotificationAsRead={vi.fn()}
          getNotifications={vi.fn()}
          setShowRead={vi.fn()}
          markAllNotificationsAsRead={vi.fn()}
        />
      </NotificationContext.Provider>
    );
  };

  return render(
    <IntlProvider locale="en" messages={messages}>
      <Harness />
    </IntlProvider>,
  );
};

describe("SlideOverNotifications push subscription", () => {
  let log;
  let error;

  beforeEach(() => {
    log = vi.spyOn(console, "log").mockImplementation(() => {});
    error = vi.spyOn(console, "error").mockImplementation(() => {});
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  test("a user who has not subscribed is offered the subscription, with no error", async () => {
    getFromOpenElisServerV2.mockResolvedValue({});
    browserSubscription(null);

    renderPanel();

    await waitFor(() => expect(log).toHaveBeenCalledWith("NotSubscribed"));
    expect(
      screen.getByRole("button", { name: "Subscribe on this Device" }),
    ).toBeInTheDocument();
    expect(error).not.toHaveBeenCalled();
  });

  test("a failed subscription shows one toast alongside the page renderer", async () => {
    getFromOpenElisServerV2.mockResolvedValue({});
    browserSubscription(null);
    navigator.serviceWorker.register = vi
      .fn()
      .mockRejectedValue(new Error("Service worker registration failed"));

    renderPanelWithPageToast();

    await waitFor(() => expect(log).toHaveBeenCalledWith("NotSubscribed"));
    fireEvent.click(
      await screen.findByRole("button", { name: "Subscribe on this Device" }),
    );

    await waitFor(() => expect(error).toHaveBeenCalled());
    expect(await screen.findByText("Subscribe failed")).toBeInTheDocument();
    expect(screen.getAllByText("Subscribe failed")).toHaveLength(1);
  });

  test("a failed subscription still shows its toast on a page without a renderer", async () => {
    getFromOpenElisServerV2.mockResolvedValue({});
    browserSubscription(null);
    navigator.serviceWorker.register = vi
      .fn()
      .mockRejectedValue(new Error("Service worker registration failed"));

    renderPanelWithPageToast({ pageDialog: false });

    await waitFor(() => expect(log).toHaveBeenCalledWith("NotSubscribed"));
    fireEvent.click(
      await screen.findByRole("button", { name: "Subscribe on this Device" }),
    );

    await waitFor(() => expect(error).toHaveBeenCalled());
    expect(await screen.findByText("Subscribe failed")).toBeInTheDocument();
    expect(screen.getAllByText("Subscribe failed")).toHaveLength(1);
  });

  test("a subscription held by this browser offers to unsubscribe", async () => {
    getFromOpenElisServerV2.mockResolvedValue({ pfEndpoint: ENDPOINT });
    browserSubscription(ENDPOINT);

    renderPanel();

    expect(
      await screen.findByRole("button", { name: "Unsubscribe" }),
    ).toBeInTheDocument();
  });

  test("a browser with no service worker registered is offered the subscription", async () => {
    getFromOpenElisServerV2.mockResolvedValue({ pfEndpoint: ENDPOINT });
    serviceWorker(undefined);

    renderPanel();

    await waitFor(() =>
      expect(log).toHaveBeenCalledWith("SubscribedOnAnotherDevice"),
    );
    expect(
      screen.getByRole("button", { name: "Subscribe on this Device" }),
    ).toBeInTheDocument();
  });

  test("a subscription held by another browser is recognized as such", async () => {
    getFromOpenElisServerV2.mockResolvedValue({ pfEndpoint: ENDPOINT });
    browserSubscription(null);

    renderPanel();

    await waitFor(() =>
      expect(log).toHaveBeenCalledWith("SubscribedOnAnotherDevice"),
    );
    expect(log).not.toHaveBeenCalledWith("NotSubscribed");
  });
});
