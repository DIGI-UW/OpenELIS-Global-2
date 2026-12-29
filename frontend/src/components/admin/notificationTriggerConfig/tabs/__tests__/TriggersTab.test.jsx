import React from "react";
import { vi } from "vitest";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../../../languages/en.json";
import TriggersTab from "../TriggersTab";

const CONFIG = {
  triggers: [
    {
      eventCode: "TEST_RESULT",
      enabled: false,
      channels: ["EMAIL"],
      recipientTypes: ["PATIENT"],
    },
  ],
  availableChannels: ["EMAIL"],
  availableRecipientTypes: ["PATIENT"],
};

const posts = [];
const addNotification = vi.fn();

vi.mock("../../../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn((url, callback) => callback(CONFIG)),
  postToOpenElisServerJsonResponse: vi.fn((url, body, callback) => {
    posts.push({ url, body: JSON.parse(body) });
    callback(JSON.parse(body));
  }),
}));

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
  NotificationKinds: { success: "success", error: "error", info: "info" },
}));

describe("TriggersTab", () => {
  beforeEach(() => {
    posts.length = 0;
    addNotification.mockClear();
  });

  it("says the triggers were saved, not that user information was added", async () => {
    render(
      <IntlProvider locale="en" messages={messages}>
        <TriggersTab />
      </IntlProvider>,
    );
    fireEvent.click(await screen.findByRole("switch"));
    fireEvent.click(screen.getByRole("button", { name: "Save Configuration" }));

    await waitFor(() => expect(addNotification).toHaveBeenCalled());
    expect(posts[0].body.triggers[0]).toMatchObject({
      eventCode: "TEST_RESULT",
      enabled: true,
    });
    const notice = addNotification.mock.calls[0][0];
    expect(notice.kind).toBe("success");
    expect(notice.message).toBe(messages["save.success"]);
    expect(notice.message).not.toMatch(/user information/i);
  });
});
