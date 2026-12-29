import React, { useCallback, useEffect, useState } from "react";
import {
  Button,
  InlineLoading,
  InlineNotification,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  Tag,
  Toggle,
} from "@carbon/react";
import { Add } from "@carbon/icons-react";
import { useIntl } from "react-intl";
import { getFromOpenElisServer } from "../../../../utils/Utils";
import { MemberModal } from "./DistributionListModals";
import { LISTS_URL, memberBody, sendJson } from "./distributionListApi";

/**
 * The members table sits inside an expanded row of the lists table. A fixed
 * layout at the row's width, with long addresses allowed to wrap, keeps an
 * open list from widening the lists table past the page and scrolling its
 * last columns out of view. Its cells take the header padding back from the
 * expanded row's wider indent, so each value sits under its header.
 */
const MEMBERS_TABLE_STYLE = { tableLayout: "fixed", width: "100%" };
const CELL = { paddingLeft: "1rem" };
const WRAP_ANYWHERE = { ...CELL, overflowWrap: "anywhere" };

/**
 * An open list: its actions and its members. Inactive members are hidden
 * until "Show inactive members" is on; they receive nothing.
 */
export default function DistributionListMembers({
  list,
  onListChanged,
  onEditList,
  onToggleList,
  notify,
}) {
  const intl = useIntl();
  const message = (id, values) => intl.formatMessage({ id }, values);
  const [members, setMembers] = useState(null);
  const [loadFailed, setLoadFailed] = useState(false);
  const [showInactive, setShowInactive] = useState(false);
  const [editing, setEditing] = useState(null);

  const load = useCallback(() => {
    setLoadFailed(false);
    getFromOpenElisServer(`${LISTS_URL}/${list.id}`, (detail) => {
      if (detail && Array.isArray(detail.members)) {
        setMembers(detail.members);
      } else {
        setLoadFailed(true);
      }
    });
  }, [list.id]);

  useEffect(() => {
    // eslint-disable-next-line react-hooks/set-state-in-effect
    load();
  }, [load]);

  const saved = () => {
    setEditing(null);
    notify("success", "admin.notifications.lists.saved");
    load();
    onListChanged();
  };

  const refreshed = () => {
    setEditing(null);
    load();
    onListChanged();
  };

  const toggleMember = (member) => {
    sendJson(
      "PUT",
      `${LISTS_URL}/${list.id}/members/${member.id}`,
      memberBody(member, { active: !member.active }),
      (status, answer) => {
        if (status >= 200 && status < 300) {
          notify("success", "admin.notifications.lists.saved");
        } else if (status === 409 && answer && answer.conflict === "stale") {
          notify("error", "error.staleSave.section");
        } else {
          notify("error", "admin.notifications.lists.saveFailed");
        }
        load();
        onListChanged();
      },
    );
  };

  const shown = (members || []).filter((m) => showInactive || m.active);

  return (
    <div data-testid={`list-members-${list.id}`} style={{ padding: "1rem 0" }}>
      <div style={{ display: "flex", gap: "0.5rem", flexWrap: "wrap" }}>
        <Button size="sm" kind="tertiary" onClick={() => onEditList(list)}>
          {message("admin.notifications.lists.edit")}
        </Button>
        <Button
          size="sm"
          kind={list.active ? "danger--tertiary" : "tertiary"}
          onClick={() => onToggleList(list)}
        >
          {message(
            list.active
              ? "admin.notifications.lists.deactivate"
              : "admin.notifications.lists.reactivate",
          )}
        </Button>
        <Button
          size="sm"
          kind="primary"
          renderIcon={Add}
          onClick={() => setEditing({})}
        >
          {message("admin.notifications.lists.addMember")}
        </Button>
      </div>
      <h5 style={{ margin: "1rem 0 0.5rem" }}>
        {message("admin.notifications.lists.col.members")}
      </h5>
      {members === null && !loadFailed && <InlineLoading />}
      {loadFailed && (
        <InlineNotification
          kind="error"
          lowContrast
          hideCloseButton
          title={message("error.title")}
          subtitle={message("admin.notifications.lists.membersLoadFailed")}
        >
          <Button size="sm" kind="ghost" onClick={load}>
            {message("common.retry")}
          </Button>
        </InlineNotification>
      )}
      {members !== null && (
        <>
          <Toggle
            id={`members-inactive-${list.id}`}
            size="sm"
            labelText={message("admin.notifications.lists.member.showInactive")}
            hideLabel={false}
            toggled={showInactive}
            onToggle={(checked) => setShowInactive(checked)}
          />
          {members.length === 0 && (
            <p data-testid="members-none">
              {message("admin.notifications.lists.member.none")}
            </p>
          )}
          {members.length > 0 && shown.length === 0 && (
            <p data-testid="members-all-inactive">
              {message("admin.notifications.lists.member.allInactive")}
            </p>
          )}
          {shown.length > 0 && (
            <Table
              size="sm"
              useZebraStyles={false}
              data-testid={`members-table-${list.id}`}
              style={MEMBERS_TABLE_STYLE}
            >
              <TableHead>
                <TableRow>
                  <TableHeader style={{ width: "16%" }}>
                    {message("common.name")}
                  </TableHeader>
                  <TableHeader style={{ width: "34%" }}>
                    {message("common.email")}
                  </TableHeader>
                  <TableHeader style={{ width: "20%" }}>
                    {message("admin.notifications.lists.member.phone")}
                  </TableHeader>
                  <TableHeader style={{ width: "12%" }}>
                    {message("common.status")}
                  </TableHeader>
                  <TableHeader style={{ width: "18%" }}>
                    {message("common.actions")}
                  </TableHeader>
                </TableRow>
              </TableHead>
              <TableBody>
                {shown.map((member) => (
                  <TableRow
                    key={member.id}
                    data-testid={`member-row-${member.id}`}
                  >
                    <TableCell style={WRAP_ANYWHERE}>{member.name}</TableCell>
                    <TableCell style={WRAP_ANYWHERE}>
                      {member.email || ""}
                    </TableCell>
                    <TableCell style={WRAP_ANYWHERE}>
                      {member.phone || ""}
                    </TableCell>
                    <TableCell style={CELL}>
                      <Tag type={member.active ? "green" : "gray"} size="sm">
                        {message(
                          member.active ? "common.active" : "common.inactive",
                        )}
                      </Tag>
                    </TableCell>
                    <TableCell style={CELL}>
                      <Button
                        size="sm"
                        kind="ghost"
                        onClick={() => setEditing(member)}
                      >
                        {message("common.edit")}
                      </Button>
                      <Button
                        size="sm"
                        kind="ghost"
                        onClick={() => toggleMember(member)}
                      >
                        {message(
                          member.active
                            ? "common.deactivate"
                            : "admin.notifications.lists.member.reactivate",
                        )}
                      </Button>
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          )}
        </>
      )}
      {editing && (
        <MemberModal
          listId={list.id}
          member={editing.id ? editing : null}
          onClose={() => setEditing(null)}
          onSaved={saved}
          onRefresh={refreshed}
        />
      )}
    </div>
  );
}
