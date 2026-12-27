import React, { useCallback, useContext, useEffect, useState } from "react";
import {
  Button,
  DataTable,
  DataTableSkeleton,
  InlineNotification,
  Modal,
  Search,
  Select,
  SelectItem,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableExpandHeader,
  TableExpandRow,
  TableExpandedRow,
  TableHead,
  TableHeader,
  TableRow,
  Tag,
} from "@carbon/react";
import { Add } from "@carbon/icons-react";
import { useIntl } from "react-intl";
import { getFromOpenElisServer } from "../../../utils/Utils";
import { NotificationContext } from "../../../layout/Layout";
import { NotificationKinds } from "../../../common/CustomNotification";
import { ListModal } from "./distributionLists/DistributionListModals";
import DistributionListMembers from "./distributionLists/DistributionListMembers";
import {
  LISTS_URL,
  listBody,
  sendJson,
} from "./distributionLists/distributionListApi";

const HEADERS = [
  { key: "name", label: "common.name" },
  { key: "members", label: "admin.notifications.lists.col.members" },
  { key: "identifiers", label: "admin.notifications.lists.identifiers" },
  { key: "usedBy", label: "admin.notifications.lists.col.usedBy" },
  { key: "active", label: "common.active" },
];

const matchesStatus = (list, status) =>
  status === "all" || (status === "active") === !!list.active;

const matchesText = (list, text) => {
  const needle = text.trim().toLowerCase();
  return (
    !needle ||
    (list.name || "").toLowerCase().includes(needle) ||
    (list.description || "").toLowerCase().includes(needle)
  );
};

/**
 * OGC-1506 FR-B7: the Distribution Lists page. Named groups of people who
 * receive priority result alerts; alert rules on a test pick a list. Lists and
 * members are deactivated, never deleted.
 */
export default function DistributionListsTab() {
  const intl = useIntl();
  const message = (id, values) => intl.formatMessage({ id }, values);
  const { setNotificationVisible, addNotification } =
    useContext(NotificationContext);
  const [lists, setLists] = useState(null);
  const [loadFailed, setLoadFailed] = useState(false);
  const [text, setText] = useState("");
  const [status, setStatus] = useState("active");
  const [editing, setEditing] = useState(null);
  const [confirming, setConfirming] = useState(null);

  const notify = useCallback(
    (kind, id) => {
      addNotification({
        kind:
          kind === "success"
            ? NotificationKinds.success
            : NotificationKinds.error,
        title: intl.formatMessage({ id: "notification.title" }),
        message: intl.formatMessage({ id }),
      });
      setNotificationVisible(true);
    },
    [addNotification, setNotificationVisible, intl],
  );

  const load = useCallback(() => {
    setLoadFailed(false);
    getFromOpenElisServer(LISTS_URL, (answer) => {
      if (Array.isArray(answer)) {
        setLists(answer);
      } else {
        setLoadFailed(true);
      }
    });
  }, []);

  useEffect(() => {
    // eslint-disable-next-line react-hooks/set-state-in-effect
    load();
  }, [load]);

  const setActive = (list, active) => {
    setConfirming(null);
    sendJson(
      "PUT",
      `${LISTS_URL}/${list.id}`,
      listBody(list, { active }),
      (answerStatus, answer) => {
        if (answerStatus >= 200 && answerStatus < 300) {
          notify("success", "admin.notifications.lists.saved");
        } else if (
          answerStatus === 409 &&
          answer &&
          answer.conflict === "stale"
        ) {
          notify("error", "error.staleSave.section");
        } else {
          notify("error", "admin.notifications.lists.saveFailed");
        }
        load();
      },
    );
  };

  const toggleList = (list) => {
    if (list.active && list.usedBy && list.usedBy.length > 0) {
      setConfirming(list);
    } else {
      setActive(list, !list.active);
    }
  };

  const listSaved = () => {
    setEditing(null);
    notify("success", "admin.notifications.lists.saved");
    load();
  };

  const listRefreshed = () => {
    setEditing(null);
    load();
  };

  const clearFilters = () => {
    setText("");
    setStatus("all");
  };

  const visible = (lists || []).filter(
    (list) => matchesStatus(list, status) && matchesText(list, text),
  );
  const byId = Object.fromEntries((lists || []).map((l) => [l.id, l]));

  const usedByText = (list) =>
    list.usedBy && list.usedBy.length > 0
      ? list.usedBy
          .map((use) =>
            use.testName
              ? message("admin.notifications.lists.usedBy.rule", {
                  rule: use.ruleName,
                  test: use.testName,
                })
              : use.ruleName,
          )
          .join("; ")
      : message("admin.notifications.lists.usedBy.none");

  const cell = (list, key) => {
    switch (key) {
      case "name":
        return (
          <div>
            <div style={{ fontWeight: 600 }}>{list.name}</div>
            {list.description && (
              <div style={{ color: "#525252" }}>{list.description}</div>
            )}
          </div>
        );
      case "members":
        return message("admin.notifications.lists.membersCount", {
          count: list.activeMemberCount,
        });
      case "identifiers":
        return message(list.mayReceiveIdentifiers ? "label.yes" : "label.no");
      case "usedBy":
        return usedByText(list);
      case "active":
        return (
          <Tag type={list.active ? "green" : "gray"} size="sm">
            {message(list.active ? "common.active" : "common.inactive")}
          </Tag>
        );
      default:
        return null;
    }
  };

  const toolbar = (
    <div
      style={{
        display: "flex",
        gap: "1rem",
        alignItems: "flex-end",
        flexWrap: "wrap",
        marginBottom: "1rem",
      }}
    >
      <div style={{ flex: "1 1 16rem" }}>
        <Search
          id="lists-search"
          size="md"
          labelText={message("admin.notifications.lists.search")}
          placeholder={message("admin.notifications.lists.search")}
          value={text}
          onChange={(e) => setText(e.target.value)}
        />
      </div>
      <div style={{ flex: "0 0 12rem" }}>
        <Select
          id="lists-status"
          labelText={message("common.status")}
          value={status}
          onChange={(e) => setStatus(e.target.value)}
        >
          <SelectItem value="active" text={message("common.active")} />
          <SelectItem value="inactive" text={message("common.inactive")} />
          <SelectItem value="all" text={message("common.all")} />
        </Select>
      </div>
      <Button renderIcon={Add} onClick={() => setEditing({})}>
        {message("admin.notifications.lists.add")}
      </Button>
    </div>
  );

  let body;
  if (loadFailed) {
    body = (
      <div data-testid="lists-load-failed">
        <InlineNotification
          kind="error"
          lowContrast
          hideCloseButton
          title={message("error.title")}
          subtitle={message("admin.notifications.lists.loadFailed")}
        />
        <Button size="sm" kind="secondary" onClick={load}>
          {message("common.retry")}
        </Button>
      </div>
    );
  } else if (lists === null) {
    body = (
      <DataTableSkeleton
        columnCount={HEADERS.length + 1}
        rowCount={3}
        showHeader={false}
        showToolbar={false}
      />
    );
  } else if (lists.length === 0) {
    body = (
      <div data-testid="lists-empty">
        <p style={{ marginBottom: "1rem" }}>
          {message("admin.notifications.lists.empty")}
        </p>
        <Button renderIcon={Add} onClick={() => setEditing({})}>
          {message("admin.notifications.lists.add")}
        </Button>
      </div>
    );
  } else {
    body = (
      <>
        {toolbar}
        {visible.length === 0 ? (
          <div data-testid="lists-no-match">
            <p style={{ marginBottom: "1rem" }}>
              {text.trim()
                ? message("admin.notifications.lists.noMatch", {
                    text: text.trim(),
                  })
                : message("admin.notifications.lists.noMatchStatus")}
            </p>
            <Button size="sm" kind="secondary" onClick={clearFilters}>
              {message("admin.notifications.lists.clearFilters")}
            </Button>
          </div>
        ) : (
          <DataTable
            rows={visible.map((list) => ({ id: list.id }))}
            headers={HEADERS.map((h) => ({
              key: h.key,
              header: message(h.label),
            }))}
          >
            {({
              rows,
              headers,
              getHeaderProps,
              getRowProps,
              getTableProps,
              getExpandHeaderProps,
            }) => (
              <TableContainer>
                <Table {...getTableProps()}>
                  <TableHead>
                    <TableRow>
                      <TableExpandHeader
                        aria-label={message(
                          "admin.notifications.lists.col.members",
                        )}
                        {...getExpandHeaderProps()}
                      />
                      {headers.map((header) => {
                        const { key, ...props } = getHeaderProps({ header });
                        return (
                          <TableHeader key={key} {...props}>
                            {header.header}
                          </TableHeader>
                        );
                      })}
                    </TableRow>
                  </TableHead>
                  <TableBody>
                    {rows.map((row) => {
                      const list = byId[row.id];
                      const { key, ...rowProps } = getRowProps({ row });
                      return (
                        <React.Fragment key={key}>
                          <TableExpandRow
                            {...rowProps}
                            aria-label={message(
                              "admin.notifications.lists.expandRow",
                              { name: list.name },
                            )}
                            data-testid={`list-row-${list.id}`}
                          >
                            {HEADERS.map((h) => (
                              <TableCell key={h.key}>
                                {cell(list, h.key)}
                              </TableCell>
                            ))}
                          </TableExpandRow>
                          {row.isExpanded && (
                            <TableExpandedRow colSpan={HEADERS.length + 1}>
                              <DistributionListMembers
                                list={list}
                                onListChanged={load}
                                onEditList={(l) => setEditing(l)}
                                onToggleList={toggleList}
                                notify={notify}
                              />
                            </TableExpandedRow>
                          )}
                        </React.Fragment>
                      );
                    })}
                  </TableBody>
                </Table>
              </TableContainer>
            )}
          </DataTable>
        )}
      </>
    );
  }

  return (
    <div>
      <h4 style={{ marginTop: "1rem" }}>
        {message("sidenav.label.admin.notifications.lists")}
      </h4>
      <p style={{ color: "#525252", marginBottom: "1rem" }}>
        {message("admin.notifications.lists.subtitle")}
      </p>
      {body}
      {editing && (
        <ListModal
          list={editing.id ? editing : null}
          onClose={() => setEditing(null)}
          onSaved={listSaved}
          onRefresh={listRefreshed}
        />
      )}
      {confirming && (
        <Modal
          open
          danger
          size="sm"
          data-testid="list-deactivate-confirm"
          modalHeading={message("admin.notifications.lists.deactivate")}
          primaryButtonText={message("admin.notifications.lists.deactivate")}
          secondaryButtonText={message("label.button.cancel")}
          onRequestClose={() => setConfirming(null)}
          onRequestSubmit={() => setActive(confirming, false)}
        >
          <p>
            {message("admin.notifications.lists.deactivate.inUse", {
              count: confirming.usedBy.length,
            })}
          </p>
        </Modal>
      )}
    </div>
  );
}
