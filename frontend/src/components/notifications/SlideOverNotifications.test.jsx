import React from "react";
import { act, render, screen } from "@testing-library/react";
import { IntlProvider } from "react-intl";
import messages from "../../languages/en.json";
import { NotificationContext } from "../layout/Layout";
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
  const getRegistration = vi.fn().mockResolvedValue(registration);
  Object.defineProperty(window.navigator, "serviceWorker", {
    configurable: true,
    value: {
      ready: registration
        ? Promise.resolve(registration)
        : new Promise(() => {}),
      getRegistration,
    },
  });
  return getRegistration;
};

const browserSubscription = (endpoint) => {
  const getSubscription = vi
    .fn()
    .mockResolvedValue(endpoint ? { endpoint } : null);
  serviceWorker({
    pushManager: {
      getSubscription,
    },
  });
  return getSubscription;
};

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

describe("SlideOverNotifications push subscription", () => {
  let error;

  beforeEach(() => {
    error = vi.spyOn(console, "error").mockImplementation(() => {});
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  const renderSettled = async () => {
    await act(async () => {
      renderPanel();
    });
  };

  const subscribeButton = () =>
    screen.queryByRole("button", { name: "Subscribe on this Device" });

  test("a user who has not subscribed is offered the subscription, with no error", async () => {
    getFromOpenElisServerV2.mockResolvedValue({});
    const getSubscription = browserSubscription(null);
    await renderSettled();
    expect(getSubscription).toHaveBeenCalled();
    expect(subscribeButton()).toBeInTheDocument();
    expect(error).not.toHaveBeenCalled();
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
    const getRegistration = serviceWorker(undefined);
    await renderSettled();
    expect(getRegistration).toHaveBeenCalled();
    expect(subscribeButton()).toBeInTheDocument();
    expect(error).not.toHaveBeenCalled();
  });

  test("a subscription held by another browser offers this browser the subscription", async () => {
    getFromOpenElisServerV2.mockResolvedValue({ pfEndpoint: ENDPOINT });
    const getSubscription = browserSubscription(null);
    await renderSettled();
    expect(getSubscription).toHaveBeenCalled();
    expect(subscribeButton()).toBeInTheDocument();
    expect(error).not.toHaveBeenCalled();
  });
});
