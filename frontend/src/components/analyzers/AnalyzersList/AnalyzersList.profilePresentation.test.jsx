import React from "react";
import { act, render, screen, within } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter, Route } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";
import {
  getAnalyzers,
  getRemoteBridges,
  getAnalyzerTypeCatalog,
  getAnalyzerTypeRevision,
} from "../../../services/analyzerService";
import AnalyzersList from "./AnalyzersList";

vi.mock("../../../services/analyzerService", () => ({
  getRemoteBridges: vi.fn((callback) => callback([])),
  getRemoteBridgeStatus: vi.fn(),
  pairRemoteBridge: vi.fn(),
  createAnalyzer: vi.fn(),
  getAnalyzer: vi.fn(),
  getAnalyzers: vi.fn(),
  getAnalyzerDeliveryIssues: vi.fn(),
  getBridgePairing: vi.fn(),
  getAnalyzerLabUnits: vi.fn(),
  getAnalyzerTypeCatalog: vi.fn(),
  getInstrumentKinds: vi.fn((callback) => callback([])),
  getInstrumentOpenRuns: vi.fn((_id, callback) => callback(0)),
  getInstrumentTestOptions: vi.fn((callback) => callback([])),
  createInstrument: vi.fn(),
  updateInstrumentDetails: vi.fn(),
  getAnalyzerTypeMapping: vi.fn(),
  getAnalyzerTypeRevision: vi.fn(),
  updateAnalyzer: vi.fn(),
}));

const renderList = () =>
  render(
    <MemoryRouter initialEntries={["/analyzers"]}>
      <IntlProvider locale="en" messages={messages}>
        <Route path="/analyzers">
          <AnalyzersList />
        </Route>
      </IntlProvider>
    </MemoryRouter>,
  );

describe("AnalyzersList profile-backed presentation", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    getAnalyzers.mockImplementation((_filters, callback) =>
      callback({
        analyzers: [
          {
            id: "1",
            name: "M1 GeneXpert A",
            type: "ASTM",
            status: "SETUP",
            profileId: "genexpert-astm",
            profileRevision: 1,
            testUnitIds: ["1"],
          },
          {
            id: "2",
            name: "Second pinned analyzer",
            type: "ASTM",
            status: "SETUP",
            profileId: "genexpert-astm",
            profileRevision: 1,
            testUnitIds: ["1"],
          },
        ],
      }),
    );
    getAnalyzerTypeCatalog.mockImplementation((callback) =>
      callback({
        schemaVersion: "1.0",
        catalogFingerprint: `sha256:${"a".repeat(64)}`,
        summary: {
          total: 1,
          inUse: 1,
          needsAttention: 1,
          deactivated: 0,
        },
        types: [
          {
            profileId: "genexpert-astm",
            revision: 1,
            revisionFingerprint: `sha256:${"b".repeat(64)}`,
            displayName: "Cepheid GeneXpert ASTM",
            source: "SHIPPED",
            status: "ACTIVE",
            protocol: "ASTM",
          },
        ],
      }),
    );
  });

  it("reads an older revision from the analyzer's own Bridge", async () => {
    getRemoteBridges.mockImplementationOnce((callback) =>
      callback([{ id: "9", name: "Lab East" }]),
    );
    getAnalyzers.mockImplementationOnce((_filters, callback) =>
      callback({
        analyzers: [
          {
            id: "3",
            name: "East",
            bridgeId: "9",
            profileId: "genexpert-astm",
            profileRevision: 1,
            status: "SETUP",
          },
        ],
      }),
    );
    getAnalyzerTypeCatalog.mockImplementation((callback, _signal, id) =>
      callback({
        types: [
          {
            profileId: "genexpert-astm",
            revision: 2,
            displayName: id === "9" ? "East type" : "Default type",
            status: "ACTIVE",
          },
        ],
      }),
    );
    getAnalyzerTypeRevision.mockImplementation(
      (profileId, revision, callback, id) =>
        callback({
          profileId,
          revision,
          displayName: id === "9" ? "East pinned" : "Default pinned",
        }),
    );
    renderList();
    expect(await screen.findByTestId("analyzer-type-3")).toHaveTextContent(
      "East pinned",
    );
    expect(getAnalyzerTypeRevision).toHaveBeenCalledWith(
      "genexpert-astm",
      1,
      expect.any(Function),
      "9",
    );
  });

  it("keeps identical profile IDs and revisions separate by Bridge", async () => {
    getRemoteBridges.mockImplementationOnce((callback) =>
      callback([
        { id: "9", name: "Lab East", url: "https://lab", fingerprint: "aa" },
      ]),
    );
    getAnalyzers.mockImplementationOnce((_filters, callback) =>
      callback({
        analyzers: [
          {
            id: "3",
            name: "East",
            bridgeId: "9",
            profileId: "genexpert-astm",
            profileRevision: 1,
            status: "SETUP",
          },
          {
            id: "4",
            name: "Default",
            profileId: "genexpert-astm",
            profileRevision: 1,
            status: "SETUP",
          },
        ],
      }),
    );
    getAnalyzerTypeCatalog.mockImplementation((callback, _signal, id) =>
      callback({
        types: [
          {
            profileId: "genexpert-astm",
            revision: 1,
            displayName: id === "9" ? "Lab type" : "Default type",
          },
        ],
      }),
    );
    renderList();
    expect(await screen.findByTestId("analyzer-type-3")).toHaveTextContent(
      "Lab type",
    );
    expect(screen.getByTestId("analyzer-type-4")).toHaveTextContent(
      "Default type",
    );
    expect(screen.getByTestId("analyzer-connection-3")).toHaveTextContent(
      "Lab East",
    );
  });

  it("presents the pinned Bridge profile by its catalog display name", async () => {
    renderList();

    expect(await screen.findByTestId("analyzer-name-1")).toHaveTextContent(
      "M1 GeneXpert A",
    );
    expect(screen.getByTestId("analyzer-type-1")).toHaveTextContent(
      "Cepheid GeneXpert ASTM",
    );
    expect(screen.getByTestId("analyzer-type-2")).toHaveTextContent(
      "Cepheid GeneXpert ASTM",
    );
    expect(getAnalyzerTypeRevision).not.toHaveBeenCalled();

    expect(screen.getAllByRole("heading", { level: 1 })).toHaveLength(1);
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent(
      "Instruments",
    );
    const breadcrumb = screen.getByRole("navigation", { name: "Breadcrumb" });
    expect(
      within(breadcrumb).getByRole("link", { name: "Home" }),
    ).toHaveAttribute("href", "/");
    expect(breadcrumb.querySelector('[aria-current="page"]')).toHaveTextContent(
      "Instruments",
    );
  });

  it("does not expose an internal profile id while the catalog loads", async () => {
    let resolveCatalog;
    getAnalyzerTypeCatalog.mockImplementation((callback) => {
      resolveCatalog = callback;
    });

    renderList();

    const typeCell = await screen.findByTestId("analyzer-type-1");
    expect(typeCell).not.toHaveTextContent("genexpert-astm");

    await act(async () => {
      resolveCatalog({
        schemaVersion: "1.0",
        catalogFingerprint: `sha256:${"a".repeat(64)}`,
        summary: {
          total: 1,
          inUse: 1,
          needsAttention: 0,
          deactivated: 0,
        },
        types: [
          {
            profileId: "genexpert-astm",
            revision: 1,
            revisionFingerprint: `sha256:${"b".repeat(64)}`,
            displayName: "Cepheid GeneXpert ASTM",
            source: "SHIPPED",
            status: "ACTIVE",
            protocol: "ASTM",
          },
        ],
      });
    });
    expect(typeCell).toHaveTextContent("Cepheid GeneXpert ASTM");
  });

  describe("when the catalog serves a newer revision of an analyzer's type", () => {
    const catalogWith = (types) => (callback) =>
      callback({
        schemaVersion: "1.0",
        catalogFingerprint: `sha256:${"a".repeat(64)}`,
        summary: { total: 1, inUse: 1, needsAttention: 0, deactivated: 0 },
        types,
      });

    const revisionTwo = {
      profileId: "genexpert-astm",
      revision: 2,
      revisionFingerprint: `sha256:${"c".repeat(64)}`,
      displayName: "Cepheid GeneXpert ASTM v2",
      source: "SHIPPED",
      status: "ACTIVE",
      protocol: "ASTM",
    };

    it("names the analyzer's own revision and the one waiting for it", async () => {
      getAnalyzerTypeCatalog.mockImplementation(catalogWith([revisionTwo]));
      getAnalyzerTypeRevision.mockImplementation(
        (_profileId, _revision, callback) =>
          callback({
            ...revisionTwo,
            revision: 1,
            displayName: "Cepheid GeneXpert ASTM",
          }),
      );

      renderList();

      const typeCell = await screen.findByTestId("analyzer-type-1");
      expect(typeCell).toHaveTextContent(
        "Cepheid GeneXpert ASTM (revision 1, revision 2 available)",
      );
      expect(typeCell).not.toHaveTextContent("v2");
      expect(screen.getByTestId("analyzer-type-2")).toHaveTextContent(
        "Cepheid GeneXpert ASTM (revision 1, revision 2 available)",
      );
      expect(getAnalyzerTypeRevision).toHaveBeenCalledTimes(1);
      expect(getAnalyzerTypeRevision).toHaveBeenCalledWith(
        "genexpert-astm",
        1,
        expect.any(Function),
        undefined,
      );
    });

    it("says the type is loading until the analyzer's revision is read", async () => {
      let resolveRevision;
      getAnalyzerTypeCatalog.mockImplementation(catalogWith([revisionTwo]));
      getAnalyzerTypeRevision.mockImplementation(
        (_profileId, _revision, callback) => {
          resolveRevision = callback;
        },
      );

      renderList();

      const typeCell = await screen.findByTestId("analyzer-type-1");
      expect(typeCell).toHaveTextContent("Loading analyzer type");

      await act(async () => {
        resolveRevision({
          ...revisionTwo,
          revision: 1,
          displayName: "Cepheid GeneXpert ASTM",
        });
      });
      expect(typeCell).toHaveTextContent(
        "Cepheid GeneXpert ASTM (revision 1, revision 2 available)",
      );
    });

    it("names the newest revision when the analyzer's revision cannot be read", async () => {
      getAnalyzerTypeCatalog.mockImplementation(catalogWith([revisionTwo]));
      getAnalyzerTypeRevision.mockImplementation(
        (_profileId, _revision, callback) => callback(undefined),
      );

      renderList();

      expect(await screen.findByTestId("analyzer-type-1")).toHaveTextContent(
        "Cepheid GeneXpert ASTM v2 (revision 1, revision 2 available)",
      );
    });

    it("does not offer a deactivated newer revision as available", async () => {
      getAnalyzerTypeCatalog.mockImplementation(
        catalogWith([{ ...revisionTwo, status: "INACTIVE" }]),
      );
      getAnalyzerTypeRevision.mockImplementation(
        (_profileId, _revision, callback) =>
          callback({
            ...revisionTwo,
            revision: 1,
            displayName: "Cepheid GeneXpert ASTM",
          }),
      );

      renderList();

      const typeCell = await screen.findByTestId("analyzer-type-1");
      expect(typeCell).toHaveTextContent("Cepheid GeneXpert ASTM (revision 1)");
      expect(typeCell).not.toHaveTextContent("available");
    });

    it("offers the newest active revision when a later one is deactivated", async () => {
      getAnalyzerTypeCatalog.mockImplementation(
        catalogWith([
          revisionTwo,
          {
            ...revisionTwo,
            revision: 3,
            revisionFingerprint: `sha256:${"e".repeat(64)}`,
            displayName: "Cepheid GeneXpert ASTM v3",
            status: "INACTIVE",
          },
        ]),
      );
      getAnalyzerTypeRevision.mockImplementation(
        (_profileId, _revision, callback) =>
          callback({
            ...revisionTwo,
            revision: 1,
            displayName: "Cepheid GeneXpert ASTM",
          }),
      );

      renderList();

      expect(await screen.findByTestId("analyzer-type-1")).toHaveTextContent(
        "Cepheid GeneXpert ASTM (revision 1, revision 2 available)",
      );
    });

    it("still says unavailable for a type the catalog does not serve", async () => {
      getAnalyzerTypeCatalog.mockImplementation(
        catalogWith([
          {
            profileId: "another-type",
            revision: 3,
            revisionFingerprint: `sha256:${"d".repeat(64)}`,
            displayName: "Another analyzer",
            source: "SHIPPED",
            status: "ACTIVE",
            protocol: "ASTM",
          },
        ]),
      );

      renderList();

      expect(await screen.findByTestId("analyzer-type-1")).toHaveTextContent(
        "Analyzer type unavailable",
      );
      expect(getAnalyzerTypeRevision).not.toHaveBeenCalled();
    });
  });
});
