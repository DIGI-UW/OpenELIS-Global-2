import React, { useState, useEffect, useRef, useCallback } from "react";
import {
  DataTable,
  TableContainer,
  Table,
  TableHead,
  TableRow,
  TableHeader,
  TableBody,
  TableCell,
  DataTableSkeleton,
  Search,
  Grid,
  Column,
  Button,
  Tag,
  OverflowMenu,
  OverflowMenuItem,
  Checkbox,
  Dropdown,
  Callout,
  InlineNotification,
} from "@carbon/react";
import { Add, CheckmarkFilled, WarningFilled } from "@carbon/icons-react";
import { Link as RouterLink } from "react-router-dom";
import AnalyzerPageHeader from "../AnalyzerPageHeader";
import AnalyzerCountChips, {
  type AnalyzerCountChip,
} from "../AnalyzerCountChips";
import { useIntl } from "react-intl";
import { useHistory, useLocation } from "react-router-dom";
import {
  getAnalyzerDeliveryIssues,
  getAnalyzers,
  getAnalyzerLabUnits,
  getAnalyzerTypeCatalog,
  type RemoteBridge,
  getAnalyzerTypeRevision,
  getInstrumentKinds,
  getInstrumentTestOptions,
  type AnalyzerFilters,
  type InstrumentKind,
  type InstrumentTestOption,
  type AnalyzersResponse,
  type AnalyzerTypeCatalog,
} from "../../../services/analyzerService";
import AnalyzerLifecycleModal, {
  type AnalyzerLifecycleAction,
} from "../AnalyzerLifecycleModal/AnalyzerLifecycleModal";
import AnalyzerSetup, {
  type AnalyzerSetupStep,
} from "../AnalyzerSetup/AnalyzerSetup";
import BridgePairing from "../BridgePairing/BridgePairing";
import InstrumentDetailsForm from "../InstrumentDetailsForm/InstrumentDetailsForm";
import ServiceStatusTag, { reasonSentence } from "../ServiceStatusTag";
import {
  analyzerResultsPath,
  importIssuesPath,
} from "../../analyserResults/analyzerResultsRoutes.jsx";

import type { Analyzer, AnalyzerStatus } from "../types";
import {
  expectsReception,
  useAnalyzerConnections,
} from "./useAnalyzerConnections";
import "./AnalyzersList.css";

// The count chips: each is a view of the analyzers the filters load.
const VIEWS = ["all", "active", "setup", "needsAttention"] as const;
type AnalyzerView = (typeof VIEWS)[number];
const VIEW_CHIPS: Record<AnalyzerView, { label: string; testId: string }> = {
  all: { label: "analyzer.stat.total", testId: "stat-total" },
  active: { label: "analyzer.stat.active", testId: "stat-active" },
  setup: { label: "analyzer.stat.setup", testId: "stat-setup" },
  needsAttention: {
    label: "analyzer.stat.needsAttention",
    testId: "stat-needs-attention",
  },
};

interface AnalyzerTableRow {
  id: string;
  name: string;
  connection: string;
  serviceStatus: string;
  nextDue: string;
  location: string;
  labUnits: string;
  type: string;
  status: AnalyzerStatus;
  actions: string;
  _analyzer: Analyzer;
}

const profileRevisionKey = (profileId: string, revision: number) =>
  `${profileId}@${revision}`;

const hasHeldResults = (analyzer: Analyzer) =>
  Number(analyzer.heldResultCount || 0) > 0;

const revisionOwnerKey = (analyzer: Analyzer, key: string) =>
  JSON.stringify([analyzer.bridgeId ?? null, key]);

const catalogRevisions = (data?: AnalyzerTypeCatalog) => {
  const latest: Record<
    string,
    { displayName: string; revision: number; adoptable?: number }
  > = {};
  (data?.types || []).forEach((type) => {
    const known = latest[type.profileId];
    const adoptable =
      type.status === "ACTIVE" &&
      (known?.adoptable === undefined || known.adoptable < type.revision)
        ? type.revision
        : known?.adoptable;
    latest[type.profileId] =
      !known || known.revision < type.revision
        ? {
            displayName: type.displayName,
            revision: type.revision,
            adoptable,
          }
        : { ...known, adoptable };
  });
  return latest;
};

const isAnalyzerSetupStep = (
  value: string | null,
): value is AnalyzerSetupStep =>
  value === "instrument" ||
  value === "assays" ||
  value === "verify" ||
  value === "connect";

// Setup's own address; the rest of the list's address survives it.
const SETUP_PARAMS = [
  "setup",
  "bridgeId",
  "analyzerId",
  "profile",
  "revision",
  "name",
  "labUnits",
];

// What setup's Connect step did, said on the list it returns to.
interface AnalyzerSetupNotice {
  kind: "activated" | "saved" | "updated";
  name: string;
}

const isAnalyzerLifecycleAction = (
  value: string | null,
): value is AnalyzerLifecycleAction =>
  value === "activate" ||
  value === "deactivate" ||
  value === "reactivate" ||
  value === "retire" ||
  value === "restore" ||
  value === "delete";

const lifecycleActionsFor = (
  status: AnalyzerStatus,
  sendsResults = true,
): AnalyzerLifecycleAction[] => {
  if (status === "RETIRED") {
    return sendsResults ? ["restore", "delete"] : ["restore"];
  }
  // An instrument that does not send results is retired, never deleted (FR-A5).
  if (!sendsResults) {
    return ["retire"];
  }
  if (status === "SETUP") {
    return ["activate", "retire", "delete"];
  }
  if (status === "INACTIVE") {
    return ["reactivate", "retire", "delete"];
  }
  if (status === "ERROR_PENDING" || status === "OFFLINE") {
    return ["reactivate", "deactivate"];
  }
  return ["deactivate"];
};

const AnalyzersList = () => {
  const intl = useIntl();
  const history = useHistory();
  const location = useLocation();
  const searchTimeoutRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  const [analyzers, setAnalyzers] = useState<Analyzer[]>([]);
  const [filteredAnalyzers, setFilteredAnalyzers] = useState<Analyzer[]>([]);
  const [remotes, setRemotes] = useState<RemoteBridge[]>([]);
  const [remoteRevisions, setRemoteRevisions] = useState<
    Record<string, ReturnType<typeof catalogRevisions>>
  >({});
  const [remoteCatalogs, setRemoteCatalogs] = useState<
    Record<string, Record<string, string>>
  >({});
  useEffect(() => {
    const controller = new AbortController();
    setRemoteCatalogs({});
    setRemoteRevisions({});
    for (const bridge of remotes) {
      getAnalyzerTypeCatalog(
        (data) => {
          if (controller.signal.aborted) return;
          const names = Object.fromEntries(
            (data?.types || []).map((type) => [
              profileRevisionKey(type.profileId, type.revision),
              type.displayName,
            ]),
          );
          setRemoteRevisions((prev) => ({
            ...prev,
            [bridge.id]: catalogRevisions(data),
          }));
          setRemoteCatalogs((previous) => ({
            ...previous,
            [bridge.id]: names,
          }));
        },
        controller.signal,
        bridge.id,
      );
    }
    return () => controller.abort();
  }, [remotes]);
  const [profileNames, setProfileNames] = useState<Record<
    string,
    string
  > | null>(null);
  const [latestRevisions, setLatestRevisions] = useState<
    Record<
      string,
      { displayName: string; revision: number; adoptable?: number }
    >
  >({});
  const [pinnedRevisionNames, setPinnedRevisionNames] = useState<
    Record<string, string | null>
  >({});
  const requestedRevisions = useRef(new Set<string>());
  const listMounted = useRef(true);
  useEffect(
    () => () => {
      listMounted.current = false;
    },
    [],
  );
  const [labUnitNames, setLabUnitNames] = useState<Record<string, string>>({});
  const [kinds, setKinds] = useState<InstrumentKind[]>([]);
  const [testOptions, setTestOptions] = useState<InstrumentTestOption[]>([]);
  const [testOptionsLoaded, setTestOptionsLoaded] = useState(false);
  // "new", or the id of the instrument whose details are open.
  const [instrumentForm, setInstrumentForm] = useState<string | null>(null);
  const [editedInstrument, setEditedInstrument] = useState<Analyzer | null>(
    null,
  );
  const [instrumentNotice, setInstrumentNotice] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [setupNotice, setSetupNotice] = useState<AnalyzerSetupNotice | null>(
    null,
  );
  // The list comes back at setup's scroll position; its notice is at the top.
  useEffect(() => {
    if (setupNotice && document.scrollingElement) {
      document.scrollingElement.scrollTop = 0;
    }
  }, [setupNotice]);
  const [searchTerm, setSearchTerm] = useState("");
  const [filters, setFilters] = useState<AnalyzerFilters>({
    status: "",
    testUnit: "",
    analyzerType: "",
  });
  const { connectionState, refreshConnections } =
    useAnalyzerConnections(analyzers);
  const connectionNeedsAttention = (analyzer: Analyzer) =>
    expectsReception(analyzer) &&
    !["running", "checking"].includes(connectionState(analyzer));
  // A chip counts exactly the analyzers its view shows.
  const inView = (analyzer: Analyzer, view: AnalyzerView) => {
    if (view === "active") {
      return (
        analyzer.status === "ACTIVE" && connectionState(analyzer) === "running"
      );
    }
    if (view === "setup") {
      return analyzer.status === "SETUP" || analyzer.status === "VALIDATION";
    }
    if (view === "needsAttention") {
      return hasHeldResults(analyzer) || connectionNeedsAttention(analyzer);
    }
    return true;
  };
  const heldAnalyzerCount = analyzers.filter(hasHeldResults).length;
  const queryParams = new URLSearchParams(location.search);
  const setupStep = queryParams.get("setup");
  const visibleSetupStep = isAnalyzerSetupStep(setupStep) ? setupStep : null;
  const setupAnalyzerId = queryParams.get("analyzerId");
  const lifecycleActionParam = queryParams.get("lifecycle");
  const lifecycleAction = isAnalyzerLifecycleAction(lifecycleActionParam)
    ? lifecycleActionParam
    : null;
  const lifecycleAnalyzerId = queryParams.get("lifecycleAnalyzerId");
  const lifecycleAnalyzer = lifecycleAnalyzerId
    ? analyzers.find((analyzer) => analyzer.id === lifecycleAnalyzerId) || null
    : null;
  const listSearch = queryParams.get("search") || "";
  const listStatus = queryParams.get("status") || "";
  const listTestUnit = queryParams.get("testUnit") || "";
  const listAnalyzerType = queryParams.get("analyzerType") || "";
  const listIncludeRetired = queryParams.get("includeRetired") === "true";
  const listSendsResults = queryParams.get("sendsResults") || "";
  const listKind = queryParams.get("kind") || "";
  const listServiceStatus = queryParams.get("serviceStatus") || "";
  const listView =
    VIEWS.find((view) => view === queryParams.get("view")) || "all";
  const selectView = (view: AnalyzerView) => {
    const params = new URLSearchParams(location.search);
    if (view === "all") {
      params.delete("view");
    } else {
      params.set("view", view);
    }
    history.push({ pathname: location.pathname, search: params.toString() });
  };
  const firstAttentionAnalyzer = analyzers.find(hasHeldResults);
  const [undeliveredCount, setUndeliveredCount] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    getAnalyzerDeliveryIssues((response) => {
      setUndeliveredCount(
        response?.status === "success" ? response.data?.count || 0 : 0,
      );
    }, controller.signal);
    return () => controller.abort();
  }, []);

  const openSetup = () => {
    const params = new URLSearchParams(location.search);
    SETUP_PARAMS.forEach((key) => params.delete(key));
    params.set("setup", "instrument");
    history.push({ pathname: "/analyzers", search: params.toString() });
  };

  const openExistingSetup = (analyzer: Analyzer, step: AnalyzerSetupStep) => {
    if (!analyzer.id) {
      return;
    }

    const params = new URLSearchParams(location.search);
    params.set("setup", step);
    params.set("analyzerId", analyzer.id);

    if (
      analyzer.profileId &&
      Number.isInteger(Number(analyzer.profileRevision)) &&
      Number(analyzer.profileRevision) >= 1
    ) {
      params.set("profile", analyzer.profileId);
      params.set("revision", String(analyzer.profileRevision));
    } else {
      params.delete("profile");
      params.delete("revision");
    }

    history.push({ pathname: "/analyzers", search: params.toString() });
  };

  const openMaintenance = (analyzer: Analyzer) => {
    if (!analyzer.id) {
      return;
    }
    history.push({
      pathname: "/analyzers/maintenance",
      search: `?${new URLSearchParams({ analyzerId: analyzer.id }).toString()}`,
    });
  };

  const openQualityControl = (analyzer: Analyzer) => {
    if (!analyzer.id) {
      return;
    }

    const returnTo = `${location.pathname}${location.search}`;
    const params = new URLSearchParams({ returnTo });
    history.push({
      pathname: `/analyzers/qc/instruments/${encodeURIComponent(analyzer.id)}`,
      search: params.toString(),
    });
  };

  const openResults = (analyzer: Analyzer) => {
    if (!analyzer.id) {
      return;
    }

    history.push(analyzerResultsPath(analyzer.id));
  };

  const openLifecycle = (
    analyzer: Analyzer,
    action: AnalyzerLifecycleAction,
  ) => {
    if (!analyzer.id) {
      return;
    }

    const params = new URLSearchParams(location.search);
    params.set("lifecycle", action);
    params.set("lifecycleAnalyzerId", analyzer.id);
    history.push({ pathname: "/analyzers", search: params.toString() });
  };

  const closeLifecycle = () => {
    const params = new URLSearchParams(location.search);
    params.delete("lifecycle");
    params.delete("lifecycleAnalyzerId");
    history.replace({ pathname: "/analyzers", search: params.toString() });
  };

  const loadAnalyzers = useCallback(
    (
      searchFilters: AnalyzerFilters = {},
      signal: AbortSignal | null = null,
    ) => {
      setLoading(true);
      getAnalyzers(
        searchFilters,
        (data: AnalyzersResponse | undefined) => {
          const list =
            data && Array.isArray(data.analyzers) ? data.analyzers : [];
          setAnalyzers(list);
          setFilteredAnalyzers(list);

          setLoading(false);
        },
        signal,
      );
    },
    [],
  );

  const reloadAnalyzers = () =>
    loadAnalyzers({
      status: listStatus,
      testUnit: listTestUnit,
      analyzerType: listAnalyzerType,
      sendsResults: listSendsResults,
      kind: listKind,
      serviceStatus: listServiceStatus,
      includeRetired: listIncludeRetired,
      ...(listSearch ? { search: listSearch } : {}),
    });

  const closeSetup = (notice?: AnalyzerSetupNotice) => {
    setSetupNotice(notice ?? null);
    const params = new URLSearchParams(location.search);
    SETUP_PARAMS.forEach((key) => params.delete(key));
    refreshConnections(setupAnalyzerId);
    reloadAnalyzers();
    // Replace, not push: Back from the list must not reopen the setup.
    history.replace({ pathname: "/analyzers", search: params.toString() });
  };

  const toggleRetired = (checked: boolean) => {
    const params = new URLSearchParams(location.search);
    if (checked) {
      params.set("includeRetired", "true");
    } else {
      params.delete("includeRetired");
    }
    history.push({ pathname: location.pathname, search: params.toString() });
  };

  useEffect(() => {
    const controller = new AbortController();
    getAnalyzerTypeCatalog((data: AnalyzerTypeCatalog | undefined) => {
      const names = Object.fromEntries(
        (data?.types || []).map((type) => [
          profileRevisionKey(type.profileId, type.revision),
          type.displayName,
        ]),
      );
      setLatestRevisions(catalogRevisions(data));
      setProfileNames(names);
    }, controller.signal);
    getInstrumentKinds(setKinds, controller.signal);
    getAnalyzerLabUnits((units) => {
      setLabUnitNames(
        Object.fromEntries(
          (Array.isArray(units) ? units : []).map((unit) => [
            String(unit.id),
            unit.name,
          ]),
        ),
      );
    }, controller.signal);
    return () => controller.abort();
  }, []);

  useEffect(() => {
    analyzers.forEach((analyzer) => {
      const profileId = analyzer.profileId;
      const revisions = analyzer.bridgeId
        ? remoteRevisions[analyzer.bridgeId]
        : latestRevisions;
      const latest = profileId ? revisions?.[profileId] : undefined;
      const revision = Number(analyzer.profileRevision);
      if (!profileId || !latest || !(revision < latest.revision)) {
        return;
      }
      const profileKey = profileRevisionKey(profileId, revision);
      const key = revisionOwnerKey(analyzer, profileKey);
      const names = analyzer.bridgeId
        ? remoteCatalogs[analyzer.bridgeId]
        : profileNames;
      if (names?.[profileKey] || requestedRevisions.current.has(key)) {
        return;
      }
      requestedRevisions.current.add(key);
      getAnalyzerTypeRevision(
        profileId,
        revision,
        (type) => {
          if (!listMounted.current) {
            return;
          }
          const name =
            type &&
            type.profileId === profileId &&
            Number(type.revision) === revision
              ? type.displayName
              : null;
          setPinnedRevisionNames((names) => ({ ...names, [key]: name }));
        },
        analyzer.bridgeId,
      );
    });
  }, [
    analyzers,
    latestRevisions,
    profileNames,
    remoteRevisions,
    remoteCatalogs,
  ]);

  useEffect(() => {
    const controller = new AbortController();
    setSearchTerm(listSearch);
    const initialFilters = {
      status: listStatus,
      testUnit: listTestUnit,
      analyzerType: listAnalyzerType,
    };
    setFilters(initialFilters);
    loadAnalyzers(
      {
        ...initialFilters,
        sendsResults: listSendsResults,
        kind: listKind,
        serviceStatus: listServiceStatus,
        includeRetired: listIncludeRetired,
        ...(listSearch ? { search: listSearch } : {}),
      },
      controller.signal,
    );

    return () => controller.abort();
  }, [
    listAnalyzerType,
    listIncludeRetired,
    listKind,
    listSearch,
    listServiceStatus,
    listSendsResults,
    listStatus,
    listTestUnit,
    loadAnalyzers,
  ]);

  // The catalogue's tests are read once, when an instrument's form first opens.
  useEffect(() => {
    if (!instrumentForm || testOptionsLoaded) {
      return undefined;
    }
    const controller = new AbortController();
    getInstrumentTestOptions((options) => {
      setTestOptions(options);
      setTestOptionsLoaded(true);
    }, controller.signal);
    return () => controller.abort();
  }, [instrumentForm, testOptionsLoaded]);

  const setListParam = (name: string, value: string) => {
    const params = new URLSearchParams(location.search);
    if (value) {
      params.set(name, value);
    } else {
      params.delete(name);
    }
    history.push({ pathname: location.pathname, search: params.toString() });
  };

  /**
   * Opens the details form with the instrument it edits kept as it was when the
   * form opened, so a search or filter that drops its row from the list never
   * turns an edit into an add.
   */
  const openInstrumentForm = (id: string, instrument: Analyzer | null) => {
    setInstrumentNotice(null);
    setEditedInstrument(instrument);
    setInstrumentForm(id);
  };

  const instrumentSaved = (name: string) => {
    setInstrumentForm(null);
    setInstrumentNotice(name);
    reloadAnalyzers();
  };

  useEffect(() => {
    const storedScrollY = sessionStorage.getItem("analyzers.scrollY");
    if (storedScrollY) {
      try {
        window.scrollTo(0, parseInt(storedScrollY, 10));
      } catch {
        // ignore
      }
    }

    const onBeforeUnload = () => {
      sessionStorage.setItem("analyzers.scrollY", String(window.scrollY));
    };
    window.addEventListener("beforeunload", onBeforeUnload);
    return () => {
      if (searchTimeoutRef.current) {
        clearTimeout(searchTimeoutRef.current);
      }
      window.removeEventListener("beforeunload", onBeforeUnload);
      sessionStorage.setItem("analyzers.scrollY", String(window.scrollY));
    };
  }, []);

  const handleSearch = (value: string) => {
    setSearchTerm(value);

    if (searchTimeoutRef.current) {
      clearTimeout(searchTimeoutRef.current);
    }

    searchTimeoutRef.current = setTimeout(() => {
      const currentLocation = history.location;
      const params = new URLSearchParams(currentLocation.search);
      if (value.trim()) {
        params.set("search", value.trim());
      } else {
        params.delete("search");
      }
      history.replace({
        pathname: currentLocation.pathname,
        search: params.toString(),
      });
    }, 300);
  };

  const handleFilterChange = (
    filterName: keyof AnalyzerFilters,
    value: string,
  ) => {
    const newFilters = { ...filters, [filterName]: value };
    setFilters(newFilters);
    const params = new URLSearchParams(location.search);
    if (value) {
      params.set(filterName, value);
    } else {
      params.delete(filterName);
    }
    history.push({
      pathname: location.pathname,
      search: params.toString(),
    });
  };

  const headers = [
    {
      key: "name",
      header: intl.formatMessage({ id: "analyzer.table.header.name" }),
    },
    {
      key: "connection",
      header: intl.formatMessage({ id: "analyzer.table.header.connection" }),
    },
    {
      key: "serviceStatus",
      header: intl.formatMessage({ id: "analyzer.table.header.serviceStatus" }),
    },
    {
      key: "nextDue",
      header: intl.formatMessage({ id: "analyzer.table.header.nextDue" }),
    },
    {
      key: "location",
      header: intl.formatMessage({ id: "analyzer.table.header.location" }),
    },
    {
      key: "labUnits",
      header: intl.formatMessage({ id: "analyzer.table.header.testUnits" }),
    },
    {
      key: "type",
      header: intl.formatMessage({ id: "analyzer.table.header.type" }),
    },
    {
      key: "status",
      header: intl.formatMessage({ id: "analyzer.table.header.status" }),
    },
    {
      key: "actions",
      header: intl.formatMessage({ id: "analyzer.table.actions" }),
    },
  ];

  const rows: AnalyzerTableRow[] = filteredAnalyzers
    .filter((analyzer) => inView(analyzer, listView))
    .map((analyzer) => {
      const sendsResults = analyzer.sendsResults !== false;
      const connection = intl.formatMessage({
        id: sendsResults
          ? `analyzer.connection.live.${connectionState(analyzer)}`
          : "analyzer.connection.notConnected",
      });

      const unifiedStatus = analyzer.status || "SETUP";
      const owner = analyzer.bridgeId
        ? remotes.find((bridge) => bridge.id === analyzer.bridgeId)
        : undefined;
      const catalog = analyzer.bridgeId
        ? remoteCatalogs[analyzer.bridgeId]
        : profileNames;
      const profileName =
        analyzer.profileId && analyzer.profileRevision && catalog
          ? catalog[
              profileRevisionKey(analyzer.profileId, analyzer.profileRevision)
            ]
          : undefined;
      const newerRevision =
        !profileName && analyzer.profileId
          ? (analyzer.bridgeId
              ? remoteRevisions[analyzer.bridgeId]
              : latestRevisions)?.[analyzer.profileId]
          : undefined;
      const onOlderRevision =
        !!newerRevision &&
        Number(analyzer.profileRevision) < newerRevision.revision;
      const pinnedName =
        onOlderRevision && analyzer.profileId
          ? pinnedRevisionNames[
              revisionOwnerKey(
                analyzer,
                profileRevisionKey(
                  analyzer.profileId,
                  Number(analyzer.profileRevision),
                ),
              )
            ]
          : undefined;
      const adoptableRevision =
        newerRevision?.adoptable !== undefined &&
        Number(analyzer.profileRevision) < newerRevision.adoptable
          ? newerRevision.adoptable
          : undefined;
      const olderRevisionName =
        onOlderRevision && pinnedName !== undefined
          ? intl.formatMessage(
              {
                id:
                  adoptableRevision === undefined
                    ? "analyzer.table.type.pinnedRevision"
                    : "analyzer.table.type.olderRevision",
              },
              {
                name: pinnedName ?? newerRevision.displayName,
                revision: analyzer.profileRevision,
                latest: adoptableRevision,
              },
            )
          : undefined;

      return {
        id: analyzer.id || "",
        name: analyzer.name || "-",
        connection: owner ? owner.name + " · " + connection : connection,
        serviceStatus: analyzer.serviceStatus || "",
        nextDue: analyzer.nextDueDate || analyzer.nextDueState || "",
        location: analyzer.location || "-",
        labUnits:
          analyzer.testUnitIds && analyzer.testUnitIds.length > 0
            ? analyzer.testUnitIds
                .map((id) => labUnitNames[String(id)] || String(id))
                .join(", ")
            : "-",
        type: !sendsResults
          ? "-"
          : profileName ||
            olderRevisionName ||
            (analyzer.profileId
              ? intl.formatMessage({
                  id:
                    catalog === null || (owner && !catalog) || onOlderRevision
                      ? "analyzer.table.type.loading"
                      : "analyzer.table.type.unavailable",
                })
              : analyzer.analyzerType || analyzer.type || "-"),
        status: unifiedStatus,
        actions: "",
        _analyzer: analyzer, // Store full analyzer object for actions (prefixed with _ to avoid conflicts)
      };
    });

  if (visibleSetupStep) {
    return (
      <div className="analyzers-list" data-testid="analyzers-list">
        <AnalyzerSetup
          key={setupAnalyzerId || "new-analyzer"}
          currentStep={visibleSetupStep}
          onClose={closeSetup}
        />
      </div>
    );
  }

  return (
    <div className="analyzers-list" data-testid="analyzers-list">
      <AnalyzerPageHeader
        testId="analyzers-list-header"
        breadcrumbs={[
          { label: "home.label", link: "/" },
          {
            label: "analyzer.page.hierarchy.root",
            link: "/analyzers",
            isCurrentPage: true,
          },
        ]}
        title={intl.formatMessage({ id: "analyzer.list.title" })}
        subtitle={intl.formatMessage({ id: "analyzer.list.subtitle" })}
        actions={
          <>
            <Button
              kind="tertiary"
              renderIcon={Add}
              data-testid="add-instrument-button"
              onClick={() => openInstrumentForm("new", null)}
            >
              {intl.formatMessage({ id: "analyzer.add.notConnected" })}
            </Button>
            <Button
              kind="primary"
              renderIcon={Add}
              data-testid="add-analyzer-button"
              onClick={openSetup}
            >
              {intl.formatMessage({ id: "analyzer.action.add" })}
            </Button>
          </>
        }
      />

      {setupNotice && (
        <div className="analyzers-list__notice">
          <InlineNotification
            kind="success"
            lowContrast
            data-testid="analyzer-setup-notice"
            title={intl.formatMessage(
              { id: `analyzer.list.notice.${setupNotice.kind}` },
              { name: setupNotice.name },
            )}
            subtitle={
              setupNotice.kind === "saved"
                ? intl.formatMessage({
                    id: "analyzer.list.notice.saved.detail",
                  })
                : undefined
            }
            onCloseButtonClick={() => setSetupNotice(null)}
          />
        </div>
      )}

      {instrumentNotice && (
        <div className="analyzers-list__notice">
          <InlineNotification
            kind="success"
            lowContrast
            data-testid="instrument-saved-notice"
            title={intl.formatMessage(
              { id: "analyzer.instrument.saved" },
              { name: instrumentNotice },
            )}
            onCloseButtonClick={() => setInstrumentNotice(null)}
          />
        </div>
      )}

      <BridgePairing onBridges={setRemotes} />

      {firstAttentionAnalyzer && (
        <Callout
          kind="warning"
          lowContrast
          data-testid="held-results-attention"
          title={intl.formatMessage(
            {
              id:
                heldAnalyzerCount === 1
                  ? "analyzer.attention.title.one"
                  : "analyzer.attention.title.many",
            },
            {
              name: firstAttentionAnalyzer.name,
              count: heldAnalyzerCount,
            },
          )}
          subtitle={intl.formatMessage({
            id: "analyzer.attention.subtitle",
          })}
          actionButtonLabel={intl.formatMessage({
            id: "analyzer.attention.review",
          })}
          onActionButtonClick={() => openResults(firstAttentionAnalyzer)}
        />
      )}

      {undeliveredCount > 0 && (
        <Callout
          kind="warning"
          lowContrast
          data-testid="delivery-issues-attention"
          title={intl.formatMessage(
            { id: "analyzer.deliveryIssues.attention.title" },
            { count: undeliveredCount },
          )}
          subtitle={intl.formatMessage({
            id: "analyzer.deliveryIssues.attention.subtitle",
          })}
          actionButtonLabel={intl.formatMessage({
            id: "analyzer.deliveryIssues.attention.review",
          })}
          onActionButtonClick={() => history.push(importIssuesPath)}
        />
      )}

      <AnalyzerCountChips
        testId="analyzers-list-stats"
        label={intl.formatMessage({ id: "analyzer.stat.label" })}
        chips={VIEWS.map((view): AnalyzerCountChip => {
          const count = analyzers.filter((analyzer) =>
            inView(analyzer, view),
          ).length;
          return {
            id: view,
            value: count,
            label: intl.formatMessage({ id: VIEW_CHIPS[view].label }),
            current: listView === view,
            warning: view === "needsAttention" && count > 0,
            testId: VIEW_CHIPS[view].testId,
            onSelect: () => selectView(view),
          };
        })}
      />

      <div
        className="analyzers-list-filters"
        data-testid="analyzers-list-filters"
      >
        <Grid>
          <Column lg={16} md={8} sm={4}>
            <Search
              data-testid="analyzer-search-input"
              placeholder={intl.formatMessage({
                id: "analyzer.search.placeholder",
              })}
              labelText={intl.formatMessage({ id: "analyzer.search.label" })}
              value={searchTerm}
              onChange={(e) => handleSearch(e.target.value)}
              size="lg"
            />
          </Column>
        </Grid>
        <Grid>
          <Column lg={4} md={4} sm={4}>
            <Dropdown
              id="status-filter"
              data-testid="analyzer-status-filter"
              titleText={intl.formatMessage({
                id: "analyzer.filter.status.label",
              })}
              label={intl.formatMessage({
                id: "analyzer.filter.status.label",
              })}
              items={[
                {
                  id: "",
                  text: intl.formatMessage({
                    id: "analyzer.filter.status.all",
                  }),
                },
                {
                  id: "INACTIVE",
                  text: intl.formatMessage({
                    id: "analyzer.status.inactive",
                  }),
                },
                {
                  id: "SETUP",
                  text: intl.formatMessage({
                    id: "analyzer.status.setup",
                  }),
                },
                {
                  id: "VALIDATION",
                  text: intl.formatMessage({
                    id: "analyzer.status.validation",
                  }),
                },
                {
                  id: "ACTIVE",
                  text: intl.formatMessage({
                    id: "analyzer.status.active",
                  }),
                },
                {
                  id: "ERROR_PENDING",
                  text: intl.formatMessage({
                    id: "analyzer.status.error_pending",
                  }),
                },
                {
                  id: "OFFLINE",
                  text: intl.formatMessage({
                    id: "analyzer.status.offline",
                  }),
                },
                {
                  id: "RETIRED",
                  text: intl.formatMessage({
                    id: "analyzer.status.retired",
                  }),
                },
              ]}
              itemToString={(item) => (item ? item.text : "")}
              selectedItem={
                filters.status
                  ? {
                      id: filters.status,
                      text: intl.formatMessage({
                        id:
                          filters.status === "ERROR_PENDING"
                            ? "analyzer.status.error_pending"
                            : `analyzer.status.${filters.status.toLowerCase()}`,
                      }),
                    }
                  : {
                      id: "",
                      text: intl.formatMessage({
                        id: "analyzer.filter.status.all",
                      }),
                    }
              }
              onChange={({ selectedItem }) => {
                if (selectedItem) {
                  handleFilterChange("status", selectedItem.id || "");
                }
              }}
              size="lg"
            />
          </Column>
          <Column lg={4} md={4} sm={4}>
            <Checkbox
              id="analyzer-show-retired"
              data-testid="analyzer-show-retired"
              labelText={intl.formatMessage({
                id: "analyzer.filter.showRetired",
              })}
              checked={listIncludeRetired}
              onChange={(_event, { checked }) => toggleRetired(checked)}
            />
          </Column>
        </Grid>
        <Grid>
          <Column lg={4} md={4} sm={4}>
            <Dropdown
              id="connection-filter"
              data-testid="analyzer-connection-filter"
              titleText={intl.formatMessage({
                id: "analyzer.filter.connection.label",
              })}
              label={intl.formatMessage({
                id: "analyzer.filter.connection.all",
              })}
              items={["", "true", "false"]}
              itemToString={(item) =>
                intl.formatMessage({
                  id:
                    item === "true"
                      ? "analyzer.filter.connection.connected"
                      : item === "false"
                        ? "analyzer.filter.connection.notConnected"
                        : "analyzer.filter.connection.all",
                })
              }
              selectedItem={listSendsResults}
              onChange={({ selectedItem }) =>
                setListParam("sendsResults", selectedItem || "")
              }
              size="lg"
            />
          </Column>
          <Column lg={4} md={4} sm={4}>
            <Dropdown
              id="kind-filter"
              data-testid="analyzer-kind-filter"
              titleText={intl.formatMessage({ id: "analyzer.field.kind" })}
              label={intl.formatMessage({ id: "analyzer.filter.kind.all" })}
              items={["", ...kinds.map((kind) => kind.id)]}
              itemToString={(item) =>
                item
                  ? kinds.find((kind) => kind.id === item)?.label || item
                  : intl.formatMessage({ id: "analyzer.filter.kind.all" })
              }
              selectedItem={listKind}
              onChange={({ selectedItem }) =>
                setListParam("kind", selectedItem || "")
              }
              size="lg"
            />
          </Column>
          <Column lg={4} md={4} sm={4}>
            <Dropdown
              id="service-status-filter"
              data-testid="analyzer-service-status-filter"
              titleText={intl.formatMessage({
                id: "analyzer.table.header.serviceStatus",
              })}
              label={intl.formatMessage({
                id: "analyzer.filter.serviceStatus.all",
              })}
              items={["", "IN_SERVICE", "OUT_OF_SERVICE"]}
              itemToString={(item) =>
                intl.formatMessage({
                  id:
                    item === "IN_SERVICE"
                      ? "analyzer.service.inService"
                      : item === "OUT_OF_SERVICE"
                        ? "analyzer.service.outOfService"
                        : "analyzer.filter.serviceStatus.all",
                })
              }
              selectedItem={listServiceStatus}
              onChange={({ selectedItem }) =>
                setListParam("serviceStatus", selectedItem || "")
              }
              size="lg"
            />
          </Column>
          <Column lg={4} md={4} sm={4}>
            <Dropdown
              id="lab-unit-filter"
              data-testid="analyzer-lab-unit-filter"
              titleText={intl.formatMessage({ id: "analyzer.filter.testUnit" })}
              label={intl.formatMessage({
                id: "analyzer.filter.testUnit.all",
              })}
              items={["", ...Object.keys(labUnitNames)]}
              itemToString={(item) =>
                item
                  ? labUnitNames[item] || item
                  : intl.formatMessage({ id: "analyzer.filter.testUnit.all" })
              }
              selectedItem={listTestUnit}
              onChange={({ selectedItem }) =>
                setListParam("testUnit", selectedItem || "")
              }
              size="lg"
            />
          </Column>
        </Grid>
      </div>

      {instrumentForm && testOptionsLoaded && (
        <Grid>
          <Column lg={16} md={8} sm={4}>
            <InstrumentDetailsForm
              key={instrumentForm}
              instrument={instrumentForm === "new" ? null : editedInstrument}
              kinds={kinds}
              labUnits={Object.entries(labUnitNames).map(([id, name]) => ({
                id,
                name,
              }))}
              testOptions={testOptions}
              onSaved={instrumentSaved}
              onCancel={() => setInstrumentForm(null)}
            />
          </Column>
        </Grid>
      )}

      <Grid>
        <Column lg={16} md={8} sm={4}>
          {loading && analyzers.length === 0 ? (
            <div data-testid="analyzers-loading">
              <DataTableSkeleton
                columnCount={headers.length}
                rowCount={5}
                showHeader={false}
                showToolbar={false}
              />
            </div>
          ) : (
            <TableContainer
              data-testid="analyzers-table-container"
              aria-busy={loading}
              className="analyzers-list-table-container"
            >
              <DataTable rows={rows} headers={headers} isSortable>
                {({
                  rows,
                  headers,
                  getHeaderProps,
                  getRowProps,
                  getTableProps,
                }) => (
                  <Table {...getTableProps()} data-testid="analyzers-table">
                    <TableHead>
                      <TableRow>
                        {headers.map((header) => (
                          <TableHeader
                            {...getHeaderProps({ header })}
                            key={header.key}
                          >
                            {header.header}
                          </TableHeader>
                        ))}
                      </TableRow>
                    </TableHead>
                    <TableBody>
                      {rows.map((row) => {
                        const analyzer = filteredAnalyzers.find(
                          (a) => a.id === row.id,
                        );
                        const unifiedStatus = analyzer?.status || "SETUP";
                        const sendsResults = analyzer?.sendsResults !== false;
                        const observation = analyzer
                          ? connectionState(analyzer)
                          : "checking";
                        const receptionUnconfirmed =
                          analyzer &&
                          expectsReception(analyzer) &&
                          observation !== "running";

                        return (
                          <TableRow
                            {...getRowProps({ row })}
                            key={row.id}
                            data-testid={`analyzer-row-${row.id}`}
                          >
                            {row.cells.map((cell) => {
                              const headerKey = cell.info.header;
                              let testId = null;
                              let cellContent = cell.value;

                              if (headerKey === "name") {
                                testId = `analyzer-name-${row.id}`;
                                const description = [
                                  analyzer?.kindLabel,
                                  analyzer?.makeModel,
                                ]
                                  .filter(Boolean)
                                  .join(" · ");
                                cellContent = (
                                  <>
                                    {analyzer?.id && sendsResults ? (
                                      <RouterLink
                                        className="analyzers-list-name"
                                        to={analyzerResultsPath(analyzer.id)}
                                      >
                                        {cell.value}
                                      </RouterLink>
                                    ) : (
                                      <span className="analyzers-list-name analyzers-list-name--plain">
                                        {cell.value}
                                      </span>
                                    )}
                                    {description && (
                                      <span
                                        className="analyzers-list-secondary"
                                        data-testid={`analyzer-kind-${row.id}`}
                                      >
                                        {description}
                                      </span>
                                    )}
                                  </>
                                );
                              } else if (headerKey === "serviceStatus") {
                                testId = `analyzer-service-status-${row.id}`;
                                const reason = analyzer?.serviceReason;
                                const more =
                                  Number(analyzer?.serviceReasonCount || 0) - 1;
                                cellContent = cell.value ? (
                                  <>
                                    <ServiceStatusTag
                                      status={cell.value}
                                      size="sm"
                                    />
                                    {reason && (
                                      <span
                                        className="analyzers-list-secondary"
                                        data-testid={`analyzer-service-reason-${row.id}`}
                                      >
                                        {reasonSentence(intl, reason)}
                                        {more > 0 &&
                                          ` ${intl.formatMessage(
                                            {
                                              id: "analyzer.service.moreReasons",
                                            },
                                            { count: more },
                                          )}`}
                                      </span>
                                    )}
                                  </>
                                ) : (
                                  "-"
                                );
                              } else if (headerKey === "nextDue") {
                                testId = `analyzer-next-due-${row.id}`;
                                const state = analyzer?.nextDueState;
                                cellContent =
                                  analyzer?.nextDueDate ||
                                  state === "NEVER_DONE" ? (
                                    <span
                                      className={
                                        state === "OVERDUE" ||
                                        state === "NEVER_DONE"
                                          ? "analyzers-list-due analyzers-list-due--overdue"
                                          : state === "DUE_SOON"
                                            ? "analyzers-list-due analyzers-list-due--soon"
                                            : "analyzers-list-due"
                                      }
                                    >
                                      {intl.formatMessage(
                                        {
                                          id:
                                            state === "NEVER_DONE"
                                              ? "analyzer.list.nextDue.neverDone"
                                              : "analyzer.list.nextDue.on",
                                        },
                                        {
                                          type:
                                            analyzer?.nextDueEventType || "",
                                          date: analyzer?.nextDueDate || "",
                                        },
                                      )}
                                    </span>
                                  ) : (
                                    "-"
                                  );
                              } else if (headerKey === "location") {
                                testId = `analyzer-location-${row.id}`;
                              } else if (
                                headerKey === "connection" &&
                                !sendsResults
                              ) {
                                testId = `analyzer-connection-${row.id}`;
                              } else if (headerKey === "connection") {
                                testId = `analyzer-connection-${row.id}`;
                                cellContent = (
                                  <span className="analyzers-list-indicator">
                                    {observation === "running" && (
                                      <CheckmarkFilled
                                        className="analyzers-list-indicator__icon analyzers-list-indicator__icon--ok"
                                        aria-hidden="true"
                                      />
                                    )}
                                    {[
                                      "missing",
                                      "unavailable",
                                      "attention",
                                      "stopped",
                                    ].includes(observation) && (
                                      <WarningFilled
                                        className="analyzers-list-indicator__icon analyzers-list-indicator__icon--warn"
                                        aria-hidden="true"
                                      />
                                    )}
                                    {cell.value}
                                  </span>
                                );
                              } else if (headerKey === "type") {
                                testId = `analyzer-type-${row.id}`;
                              } else if (headerKey === "labUnits") {
                                testId = `analyzer-lab-units-${row.id}`;
                              } else if (
                                headerKey === "status" &&
                                !sendsResults &&
                                unifiedStatus !== "RETIRED"
                              ) {
                                testId = `analyzer-status-${row.id}`;
                                cellContent = "-";
                              } else if (headerKey === "status") {
                                testId = `analyzer-status-${row.id}`;
                                const statusColorMap: Record<
                                  AnalyzerStatus,
                                  "gray" | "blue" | "green" | "red" | "purple"
                                > = {
                                  INACTIVE: "gray",
                                  SETUP: "gray",
                                  VALIDATION: "blue",
                                  ACTIVE: "green",
                                  ERROR_PENDING: "red", // Carbon doesn't support "orange", use "red" for error states
                                  OFFLINE: "red",
                                  RETIRED: "gray",
                                };
                                const statusColor = receptionUnconfirmed
                                  ? ["checking", "unknown"].includes(
                                      observation,
                                    )
                                    ? "gray"
                                    : "red"
                                  : statusColorMap[unifiedStatus] || "gray";
                                // Convert ERROR_PENDING to error_pending for i18n key
                                const statusKey = receptionUnconfirmed
                                  ? `analyzer.connection.live.${observation}`
                                  : unifiedStatus === "ERROR_PENDING"
                                    ? "analyzer.status.error_pending"
                                    : `analyzer.status.${unifiedStatus.toLowerCase()}`;
                                cellContent = (
                                  <span className="analyzers-list-status">
                                    <Tag
                                      type={statusColor}
                                      data-testid={`status-badge-${row.id}`}
                                    >
                                      {intl.formatMessage({
                                        id: statusKey,
                                      })}
                                    </Tag>
                                    {analyzer && hasHeldResults(analyzer) && (
                                      <RouterLink
                                        className="analyzers-list-held"
                                        to={analyzerResultsPath(
                                          analyzer.id || "",
                                        )}
                                        data-testid={`held-results-tag-${row.id}`}
                                      >
                                        <WarningFilled
                                          className="analyzers-list-indicator__icon analyzers-list-indicator__icon--warn"
                                          aria-hidden="true"
                                        />
                                        {intl.formatMessage(
                                          { id: "analyzer.status.held" },
                                          { count: analyzer.heldResultCount },
                                        )}
                                      </RouterLink>
                                    )}
                                  </span>
                                );
                              } else if (headerKey === "actions") {
                                testId = `analyzer-actions-${row.id}`;
                                cellContent = analyzer ? (
                                  <OverflowMenu
                                    flipped
                                    aria-label={intl.formatMessage({
                                      id: "analyzer.table.actions",
                                    })}
                                    iconDescription={intl.formatMessage({
                                      id: "analyzer.table.actions",
                                    })}
                                    data-testid={`analyzer-row-overflow-${row.id}`}
                                  >
                                    {sendsResults && (
                                      <OverflowMenuItem
                                        itemText={intl.formatMessage({
                                          id: "analyzer.action.viewResults",
                                        })}
                                        onClick={() => openResults(analyzer)}
                                        data-testid={`analyzer-action-view-results-${row.id}`}
                                      />
                                    )}
                                    <OverflowMenuItem
                                      itemText={intl.formatMessage({
                                        id: "analyzer.action.editDetails",
                                      })}
                                      onClick={() =>
                                        openInstrumentForm(
                                          analyzer.id || "",
                                          analyzer,
                                        )
                                      }
                                      data-testid={`analyzer-action-edit-details-${row.id}`}
                                    />
                                    {sendsResults && (
                                      <OverflowMenuItem
                                        itemText={intl.formatMessage({
                                          id: "analyzer.action.editSetup",
                                        })}
                                        onClick={() =>
                                          openExistingSetup(
                                            analyzer,
                                            "instrument",
                                          )
                                        }
                                        data-testid={`analyzer-action-edit-setup-${row.id}`}
                                      />
                                    )}
                                    {sendsResults &&
                                      analyzer.profileId &&
                                      Number.isInteger(
                                        Number(analyzer.profileRevision),
                                      ) &&
                                      Number(analyzer.profileRevision) >= 1 && (
                                        <OverflowMenuItem
                                          itemText={intl.formatMessage({
                                            id: "analyzer.action.configureConnection",
                                          })}
                                          onClick={() =>
                                            openExistingSetup(
                                              analyzer,
                                              "connect",
                                            )
                                          }
                                          data-testid={`analyzer-action-configure-connection-${row.id}`}
                                        />
                                      )}
                                    <OverflowMenuItem
                                      itemText={intl.formatMessage({
                                        id: "analyzer.action.qualityControl",
                                      })}
                                      onClick={() =>
                                        openQualityControl(analyzer)
                                      }
                                      data-testid={`analyzer-action-quality-control-${row.id}`}
                                    />
                                    <OverflowMenuItem
                                      itemText={intl.formatMessage({
                                        id: "analyzer.action.maintenance",
                                      })}
                                      onClick={() => openMaintenance(analyzer)}
                                      data-testid={`analyzer-action-maintenance-${row.id}`}
                                    />
                                    {(unifiedStatus === "ACTIVE" &&
                                    ["stopped", "attention"].includes(
                                      observation,
                                    )
                                      ? ([
                                          "reactivate",
                                          ...lifecycleActionsFor(unifiedStatus),
                                        ] as AnalyzerLifecycleAction[])
                                      : lifecycleActionsFor(
                                          unifiedStatus,
                                          sendsResults,
                                        )
                                    ).map((action) => (
                                      <OverflowMenuItem
                                        key={action}
                                        itemText={intl.formatMessage({
                                          id: `analyzer.action.${action}`,
                                        })}
                                        onClick={() =>
                                          openLifecycle(analyzer, action)
                                        }
                                        data-testid={`analyzer-action-${action}-${row.id}`}
                                      />
                                    ))}
                                  </OverflowMenu>
                                ) : null;
                              }

                              return (
                                <TableCell key={cell.id} data-testid={testId}>
                                  {cellContent}
                                </TableCell>
                              );
                            })}
                          </TableRow>
                        );
                      })}
                    </TableBody>
                  </Table>
                )}
              </DataTable>
            </TableContainer>
          )}
        </Column>
      </Grid>

      {lifecycleAction && lifecycleAnalyzer && (
        <AnalyzerLifecycleModal
          key={`${lifecycleAction}-${lifecycleAnalyzer.id}`}
          action={lifecycleAction}
          analyzer={lifecycleAnalyzer}
          open
          onClose={closeLifecycle}
          onConfirm={(analyzerId) => {
            refreshConnections(analyzerId);
            reloadAnalyzers();
          }}
        />
      )}
    </div>
  );
};

export default AnalyzersList;
