import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../languages/en.json";
import { NotificationContext } from "../layout/contexts";
import { useNotificationList } from "../layout/notificationList";
import GenericSampleOrderImport from "./GenericSampleOrderImport";

vi.mock("../common/PageBreadCrumb", () => ({ default: () => null }));

const Providers = ({ children }) => {
  const list = useNotificationList();
  const [notificationVisible, setNotificationVisible] = React.useState(false);
  return (
    <NotificationContext.Provider
      value={{ ...list, notificationVisible, setNotificationVisible }}
    >
      <IntlProvider locale="en" messages={messages}>
        {children}
      </IntlProvider>
    </NotificationContext.Provider>
  );
};

const chooseFile = (container) =>
  fireEvent.change(container.querySelector('input[type="file"]'), {
    target: { files: [new File(["a"], "a.csv", { type: "text/csv" })] },
  });

const importSamples = async (props) => {
  const reply = (body) =>
    fetch.mockResolvedValueOnce({ json: () => Promise.resolve(body) });
  const { container } = render(<GenericSampleOrderImport {...props} />, {
    wrapper: Providers,
  });
  chooseFile(container);
  reply({ valid: true, previewRows: [], errors: [] });
  fireEvent.click(
    screen.getByRole("button", { name: messages["label.button.validate"] }),
  );
  await screen.findByText(messages["import.status.valid"]);
  reply({
    success: true,
    totalCreated: 3,
    totalFailed: 0,
    createdAccessionNumbers: ["LAB-1", "LAB-2", "LAB-3"],
  });
  fireEvent.click(
    screen.getByRole("button", { name: messages["label.button.import"] }),
  );
  fireEvent.click(await screen.findByRole("button", { name: /\(3\)/ }));
  return container;
};

describe("GenericSampleOrderImport print all", () => {
  let open;

  beforeEach(() => {
    vi.stubGlobal("fetch", vi.fn());
    // What browsers do with several windows from one click
    open = vi
      .spyOn(window, "open")
      .mockReturnValueOnce({ closed: false })
      .mockReturnValue(null);
  });
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  it("links every blocked sample and shows one toast", async () => {
    const container = await importSamples();

    expect(open).toHaveBeenCalledTimes(3);
    expect(
      screen.getAllByRole("link").map((link) => link.getAttribute("href")),
    ).toEqual([
      expect.stringContaining("labNo=LAB-2&"),
      expect.stringContaining("labNo=LAB-3&"),
    ]);
    expect(container.querySelectorAll(".toastDisplay > *")).toHaveLength(1);

    chooseFile(container);
    expect(screen.queryByRole("link")).not.toBeInTheDocument();
  });

  it("leaves the toast to the host page when embedded", async () => {
    const container = await importSamples({ showBreadcrumbs: false });

    expect(screen.getAllByRole("link")).toHaveLength(2);
    expect(container.querySelector(".toastDisplay")).toBeNull();
  });
});
