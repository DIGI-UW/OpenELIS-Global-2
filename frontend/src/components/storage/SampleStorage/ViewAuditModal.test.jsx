import React from "react";
import { act, render, screen, within } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { getFromOpenElisServer } from "../../utils/Utils";
import messages from "../../../languages/en.json";
import ViewAuditModal from "./ViewAuditModal";

vi.mock("../../utils/Utils", async () => ({
  ...(await vi.importActual("../../utils/Utils")),
  getFromOpenElisServer: vi.fn(),
}));

test("keeps the current sample's movements when an earlier response arrives late", () => {
  const sampleA = { sampleItemId: "1", sampleItemExternalId: "SAMPLE-A" };
  const sampleB = { sampleItemId: "2", sampleItemExternalId: "SAMPLE-B" };
  const onClose = vi.fn();
  const modal = (sample) => (
    <IntlProvider locale="en" messages={messages}>
      <ViewAuditModal
        open={Boolean(sample)}
        sample={sample}
        onClose={onClose}
      />
    </IntlProvider>
  );

  const { rerender } = render(modal(sampleA));
  rerender(modal(null));
  rerender(modal(sampleB));

  const requests = getFromOpenElisServer.mock.calls;
  expect(requests.map(([url]) => url)).toEqual([
    "/rest/storage/sample-items/1/movements",
    "/rest/storage/sample-items/2/movements",
  ]);
  const [[, respondA], [, respondB]] = requests;

  act(() => respondB([{ id: "movement-b", reason: "Sample B moved" }]));
  const dialog = within(screen.getByRole("dialog"));
  expect(dialog.getByRole("cell", { name: "Sample B moved" })).toBeVisible();

  act(() => respondA([{ id: "movement-a", reason: "Sample A moved" }]));
  expect(
    dialog.queryByRole("cell", { name: "Sample A moved" }),
  ).not.toBeInTheDocument();
  expect(dialog.getByRole("cell", { name: "Sample B moved" })).toBeVisible();
});
