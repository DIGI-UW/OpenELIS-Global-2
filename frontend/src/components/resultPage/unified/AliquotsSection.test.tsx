import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { IntlProvider } from "react-intl";
import { vi } from "vitest";
import messages from "../../../languages/en.json";

vi.mock("../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerJsonResponse: vi.fn(),
}));
import {
  getFromOpenElisServer,
  postToOpenElisServerJsonResponse,
} from "../../utils/Utils";
import AliquotsSection from "./AliquotsSection";
import { ConfigurationContext } from "../../layout/contexts";

const getMock = getFromOpenElisServer as ReturnType<typeof vi.fn>;
const postJsonMock = postToOpenElisServerJsonResponse as ReturnType<
  typeof vi.fn
>;

const createAliquot = (
  response: Record<string, unknown>,
  onCreated: () => void,
) => {
  postJsonMock.mockImplementation(
    (_url: string, _body: string, cb: (body: unknown) => void) => cb(response),
  );
  render(
    <IntlProvider locale="en" messages={messages}>
      <AliquotsSection
        accessionNumber="DEV1"
        sampleItemId="41"
        open={true}
        onToggle={() => {}}
        onCreated={onCreated}
      />
    </IntlProvider>,
  );
  fireEvent.change(screen.getByLabelText("Total quantity to transfer"), {
    target: { value: "1" },
  });
  fireEvent.click(screen.getByTestId("aliquot-create"));
};

describe("AliquotsSection", () => {
  beforeEach(() => {
    getMock.mockReset();
    postJsonMock.mockReset();
  });

  it("dates an aliquot in the site's date format", () => {
    getMock.mockImplementation((_url: string, cb: (body: unknown) => void) =>
      cb({
        sampleItems: [
          {
            id: "41",
            childAliquots: [
              {
                externalId: "DEV1.1",
                createdDate: new Date(2027, 11, 31, 12).getTime(),
              },
            ],
          },
        ],
      }),
    );
    render(
      <ConfigurationContext.Provider
        value={
          {
            configurationProperties: { DEFAULT_DATE_LOCALE: "fr-FR" },
          } as React.ContextType<typeof ConfigurationContext>
        }
      >
        <IntlProvider locale="en" messages={messages}>
          <AliquotsSection
            accessionNumber="DEV1"
            sampleItemId="41"
            open={true}
            onToggle={() => {}}
          />
        </IntlProvider>
      </ConfigurationContext.Provider>,
    );

    expect(screen.getByText("31/12/2027")).toBeInTheDocument();
  });

  it("tells the panel once aliquots are created, so the parent's quantity reloads", () => {
    const onCreated = vi.fn();

    createAliquot({ aliquots: [{ externalId: "DEV1.1" }] }, onCreated);

    expect(postJsonMock).toHaveBeenCalledTimes(1);
    expect(onCreated).toHaveBeenCalledTimes(1);
  });

  it("does not report a refused create", () => {
    const onCreated = vi.fn();

    createAliquot({ message: "Insufficient quantity" }, onCreated);

    expect(screen.getByText("Insufficient quantity")).toBeInTheDocument();
    expect(onCreated).not.toHaveBeenCalled();
  });
});
