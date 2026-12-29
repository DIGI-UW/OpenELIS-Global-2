vi.mock("../../../services/analyzerService", () => ({
  getRemoteBridges: vi.fn((callback) => callback([])),
  getRemoteBridgeStatus: vi.fn(),
  pairRemoteBridge: vi.fn(),
  getBridgePairing: vi.fn(),
  pairBridge: vi.fn(),
}));

import React from "react";
import { render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import userEvent from "@testing-library/user-event";
import { vi } from "vitest";
import { IntlProvider } from "react-intl";
import BridgePairing from "./BridgePairing";
import {
  getRemoteBridges,
  getRemoteBridgeStatus,
  pairRemoteBridge,
  getBridgePairing,
  pairBridge,
} from "../../../services/analyzerService";
import messages from "../../../languages/en.json";

const UNPAIRED = {
  bridgeUrl: "https://bridge.openelis.org:8443",
  paired: false,
  pairsAutomatically: false,
};
const PAIRED = {
  ...UNPAIRED,
  paired: true,
  bridgeCertificateSha256: "ab".repeat(32),
  clientCertificateSha256: "cd".repeat(32),
  pairedAt: "2026-10-08T12:00:00Z",
};

const renderPairing = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <BridgePairing />
    </IntlProvider>,
  );

describe("BridgePairing", () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it("adds a named Bridge without replacing the configured pairing", async () => {
    getBridgePairing.mockImplementation((callback) => callback(PAIRED));
    getRemoteBridges.mockImplementationOnce((callback) => callback([]));
    getRemoteBridgeStatus.mockImplementation((_id, callback) =>
      callback({ ...PAIRED, pinCheck: "MATCHES" }),
    );
    pairRemoteBridge.mockImplementation((body, callback) =>
      callback({ ...body, id: "2" }),
    );
    renderPairing();
    await userEvent.click(screen.getByRole("button", { name: "Add Bridge" }));
    const modal = within(await screen.findByRole("dialog"));
    await userEvent.type(modal.getByLabelText("Bridge name"), "Lab East");
    await userEvent.type(
      modal.getByLabelText("Bridge HTTPS address"),
      "https://east:8442",
    );
    await userEvent.type(modal.getByLabelText("Pairing code"), "EXAMPLE");
    expect(modal.getByRole("button", { name: "Pair" })).toBeDisabled();
    await userEvent.type(
      modal.getByLabelText("Bridge certificate fingerprint"),
      "aa".repeat(32),
    );
    await userEvent.click(modal.getByRole("button", { name: "Pair" }));
    expect(pairRemoteBridge).toHaveBeenCalledWith(
      {
        name: "Lab East",
        url: "https://east:8442",
        code: "EXAMPLE",
        fingerprint: "aa".repeat(32),
      },
      expect.any(Function),
    );
    expect(await screen.findByText("Lab East")).toBeVisible();
    expect(screen.getByText(PAIRED.bridgeUrl)).toBeVisible();
    expect(getRemoteBridgeStatus).toHaveBeenCalledWith(
      "2",
      expect.any(Function),
      expect.any(AbortSignal),
    );
    expect(pairBridge).not.toHaveBeenCalled();
  });

  it("asks for the code while the Bridge is unpaired, then shows the pairing", async () => {
    getBridgePairing.mockImplementation((callback) => callback(UNPAIRED));
    pairBridge.mockImplementation((code, fingerprint, callback) =>
      callback(PAIRED),
    );
    renderPairing();

    expect(
      screen.getByText("The Analyzer Bridge is not paired"),
    ).toBeInTheDocument();
    await userEvent.type(screen.getByLabelText("Pairing code"), "ABCD-EFGH");
    expect(screen.getByTestId("bridge-pairing-submit")).toBeDisabled();
    await userEvent.type(
      screen.getByLabelText("Bridge certificate fingerprint"),
      "ab".repeat(32),
    );
    await userEvent.click(screen.getByTestId("bridge-pairing-submit"));

    expect(pairBridge).toHaveBeenCalledWith(
      "ABCD-EFGH",
      "ab".repeat(32),
      expect.any(Function),
    );
    await waitFor(() =>
      expect(screen.getByTestId("bridge-pairing-paired")).toHaveTextContent(
        "Paired with the Analyzer Bridge",
      ),
    );
    expect(screen.getByTestId("bridge-pairing-paired")).toHaveTextContent(
      "abababababababab",
    );
  });

  it("says the stored key cannot be read instead of promising to pair on its own", () => {
    getBridgePairing.mockImplementation((callback) =>
      callback({ ...UNPAIRED, clientKeyReadable: false }),
    );
    renderPairing();

    expect(screen.getByTestId("bridge-pairing-unpaired")).toHaveTextContent(
      "OpenELIS cannot read the key it stored for the Bridge",
    );
    expect(
      screen.queryByText(/pairs with the code it is configured with/),
    ).not.toBeInTheDocument();
    expect(screen.getByLabelText("Pairing code")).toBeInTheDocument();
  });

  it("uses the installer certificate for a bundled Bridge", async () => {
    getBridgePairing.mockImplementation((callback) =>
      callback({ ...UNPAIRED, bundledCertificate: true }),
    );
    renderPairing();
    expect(
      screen.queryByLabelText("Bridge certificate fingerprint"),
    ).not.toBeInTheDocument();
    await userEvent.type(screen.getByLabelText("Pairing code"), "CODE");
    await userEvent.click(screen.getByTestId("bridge-pairing-submit"));
    expect(pairBridge).toHaveBeenCalledWith("CODE", "", expect.any(Function));
  });

  it("names why the Bridge refused the code", async () => {
    getBridgePairing.mockImplementation((callback) => callback(UNPAIRED));
    pairBridge.mockImplementation((code, fingerprint, callback) =>
      callback({
        errorKey: "analyzer.bridgePairing.error.wrongCode",
        status: 422,
      }),
    );
    renderPairing();

    await userEvent.type(screen.getByLabelText("Pairing code"), "WRONG");
    expect(screen.getByTestId("bridge-pairing-submit")).toBeDisabled();
    await userEvent.type(
      screen.getByLabelText("Bridge certificate fingerprint"),
      "ab".repeat(32),
    );
    await userEvent.click(screen.getByTestId("bridge-pairing-submit"));

    // A problem with the code is said on the field itself.
    expect(
      await screen.findByText("The Bridge did not accept that code."),
    ).toBeInTheDocument();
    expect(screen.getByLabelText("Pairing code")).toBeInvalid();
    expect(screen.queryByTestId("bridge-pairing-paired")).toBeNull();
  });

  it("reports a Bridge it could not reach as a notification, not a field error", async () => {
    getBridgePairing.mockImplementation((callback) =>
      callback({ ...UNPAIRED, bundledCertificate: true }),
    );
    pairBridge.mockImplementation((code, fingerprint, callback) =>
      callback({
        errorKey: "analyzer.bridgePairing.error.unreachable",
        status: 502,
      }),
    );
    renderPairing();

    await userEvent.type(screen.getByLabelText("Pairing code"), "ABCD");
    await userEvent.click(screen.getByTestId("bridge-pairing-submit"));

    expect(await screen.findByTestId("bridge-pairing-error")).toHaveTextContent(
      "OpenELIS could not reach the Analyzer Bridge.",
    );
    expect(screen.getByLabelText("Pairing code")).not.toBeInvalid();
  });

  it("shows the pairing as labelled facts and offers to pair again in a dialog", async () => {
    getBridgePairing.mockImplementation((callback) => callback(PAIRED));
    pairBridge.mockImplementation((code, fingerprint, callback) =>
      callback({ ...PAIRED, pairedAt: "2026-10-13T09:00:00Z" }),
    );
    renderPairing();

    const paired = screen.getByTestId("bridge-pairing-paired");
    expect(paired).toHaveTextContent("Bridge");
    expect(paired).toHaveTextContent("https://bridge.openelis.org:8443");
    expect(paired).toHaveTextContent("Certificate");
    expect(paired).toHaveTextContent("Paired on");
    expect(screen.queryByTestId("bridge-pairing-form")).toBeNull();

    await userEvent.click(screen.getByTestId("bridge-pairing-again"));
    const dialog = screen.getByRole("dialog", {
      name: "Pair with the Analyzer Bridge",
    });
    expect(screen.getByTestId("bridge-pairing-form")).toBeInTheDocument();
    await userEvent.type(screen.getByLabelText("Pairing code"), "NEW-CODE");
    const pair = within(dialog).getByRole("button", { name: "Pair" });
    expect(pair).toBeDisabled();
    await userEvent.type(
      within(dialog).getByLabelText("Bridge certificate fingerprint"),
      "de".repeat(32),
    );
    await userEvent.click(pair);

    expect(pairBridge).toHaveBeenCalledWith(
      "NEW-CODE",
      "de".repeat(32),
      expect.any(Function),
    );
    await waitFor(() =>
      expect(screen.queryByRole("dialog")).not.toBeInTheDocument(),
    );
  });

  it("says when the Bridge presents a different certificate and asks for its code", () => {
    getBridgePairing.mockImplementation((callback) =>
      callback({ ...PAIRED, pinCheck: "OTHER_CERTIFICATE" }),
    );
    renderPairing();

    expect(screen.getByTestId("bridge-pairing-stale")).toHaveTextContent(
      "Paired with a different Bridge certificate",
    );
    expect(screen.getByTestId("bridge-pairing-stale")).toHaveTextContent(
      "abababababababab",
    );
    expect(screen.queryByTestId("bridge-pairing-paired")).toBeNull();
    expect(screen.getByTestId("bridge-pairing-form")).toBeInTheDocument();
  });

  it("says when the Bridge lost the pairing", () => {
    getBridgePairing.mockImplementation((callback) =>
      callback({
        ...PAIRED,
        pinCheck: "BRIDGE_UNPAIRED",
        pairsAutomatically: true,
      }),
    );
    renderPairing();

    expect(screen.getByTestId("bridge-pairing-stale")).toHaveTextContent(
      "The Analyzer Bridge lost its pairing",
    );
    expect(screen.getByTestId("bridge-pairing-stale")).toHaveTextContent(
      "OpenELIS pairs with the code it is configured with on its own.",
    );
  });

  it("shows a pin the Bridge confirms as paired", () => {
    getBridgePairing.mockImplementation((callback) =>
      callback({ ...PAIRED, pinCheck: "MATCHES" }),
    );
    renderPairing();

    expect(screen.getByTestId("bridge-pairing-paired")).toBeInTheDocument();
    expect(screen.queryByTestId("bridge-pairing-stale")).toBeNull();
  });

  it("says when no Bridge is configured instead of showing nothing (OGC-1546)", () => {
    getBridgePairing.mockImplementation((callback) =>
      callback({ ...UNPAIRED, bridgeUrl: "" }),
    );
    renderPairing();

    expect(
      screen.getByTestId("bridge-pairing-not-configured"),
    ).toHaveTextContent(
      "No Analyzer Bridge address is configured for OpenELIS.",
    );
  });

  it("says no Bridge is configured when a paired install lost its address (OGC-1546)", () => {
    getBridgePairing.mockImplementation((callback) =>
      callback({ ...PAIRED, bridgeUrl: "", pinCheck: null }),
    );
    renderPairing();

    expect(
      screen.getByTestId("bridge-pairing-not-configured"),
    ).toHaveTextContent(
      "No Analyzer Bridge address is configured for OpenELIS.",
    );
    expect(screen.queryByText("Paired with the Analyzer Bridge")).toBeNull();
  });

  it("says when the paired Bridge cannot be reached instead of showing it paired (OGC-1546)", () => {
    getBridgePairing.mockImplementation((callback) =>
      callback({ ...PAIRED, pinCheck: "UNREACHABLE" }),
    );
    renderPairing();

    expect(screen.getByTestId("bridge-pairing-unreachable")).toHaveTextContent(
      "OpenELIS could not reach the Analyzer Bridge.",
    );
    expect(screen.queryByTestId("bridge-pairing-paired")).toBeNull();
  });

  it("shows nothing when the pairing status cannot be read", () => {
    getBridgePairing.mockImplementation((callback) => callback(undefined));
    renderPairing();

    expect(screen.queryByTestId("bridge-pairing")).toBeNull();
  });
});
