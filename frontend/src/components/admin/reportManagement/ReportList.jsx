import React, { useEffect, useMemo, useState } from "react";
import {
  Button,
  DataTable,
  InlineLoading,
  InlineNotification,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableHeader,
  TableRow,
  TableToolbar,
  TableToolbarContent,
  TableToolbarSearch,
  Tag,
  Toggle,
} from "@carbon/react";
import { FormattedMessage, useIntl } from "react-intl";
import { getFromOpenElisServer } from "../../utils/Utils";
import PatientReportSettings from "./PatientReportSettings";
import { reportCatalog } from "./reportCatalog";

/**
 * The reports of Report Management (RM-4, RM-5): the reports of the Reports
 * menu, with a search over name and category. Only the patient report is
 * configured here, through Edit, which opens its row in place; the others are
 * managed in code and listed only while "Show not configurable" is on.
 */
export default function ReportList() {
  const intl = useIntl();
  const [search, setSearch] = useState("");
  const [showAll, setShowAll] = useState(false);
  const [menu, setMenu] = useState(undefined);
  const [openId, setOpenId] = useState(null);
  const [notice, setNotice] = useState(null);

  useEffect(() => {
    let current = true;
    getFromOpenElisServer("/rest/menu", (answer) => {
      if (current) {
        setMenu(Array.isArray(answer) ? answer : null);
      }
    });
    return () => {
      current = false;
    };
  }, []);

  const reports = useMemo(() => reportCatalog(intl, menu), [intl, menu]);

  const term = search.trim().toLowerCase();
  const visible = reports.filter(
    (report) =>
      report.id === openId ||
      ((showAll || report.configurable) &&
        `${report.name} ${report.category}`.toLowerCase().includes(term)),
  );
  const hidden = reports.filter((report) => !report.configurable).length;

  const headers = [
    {
      key: "name",
      header: intl.formatMessage({ id: "admin.reports.list.col.report" }),
    },
    {
      key: "category",
      header: intl.formatMessage({ id: "admin.reports.list.col.category" }),
    },
    {
      key: "template",
      header: intl.formatMessage({ id: "admin.reports.list.col.template" }),
    },
    {
      key: "actions",
      header: intl.formatMessage({ id: "admin.reports.list.col.actions" }),
    },
  ];
  const byId = Object.fromEntries(reports.map((report) => [report.id, report]));

  if (menu === undefined) {
    return (
      <InlineLoading
        description={intl.formatMessage({ id: "loading.description" })}
      />
    );
  }
  if (menu === null) {
    return (
      <InlineNotification
        kind="error"
        lowContrast
        hideCloseButton
        title={intl.formatMessage({ id: "admin.reports.list.loadFailed" })}
      />
    );
  }

  const close = (savedText) => {
    setOpenId(null);
    setNotice(savedText);
  };

  return (
    <>
      {notice && (
        <InlineNotification
          kind="success"
          lowContrast
          role="status"
          title={notice}
          onClose={() => setNotice(null)}
        />
      )}
      <DataTable rows={visible} headers={headers}>
        {({ rows, headers: columns, getHeaderProps, getTableProps }) => (
          <TableContainer>
            <TableToolbar>
              <TableToolbarContent>
                <TableToolbarSearch
                  persistent
                  placeholder={intl.formatMessage({
                    id: "admin.reports.list.search",
                  })}
                  labelText={intl.formatMessage({
                    id: "admin.reports.list.search",
                  })}
                  onChange={(event) => setSearch(event?.target?.value || "")}
                />
                <Toggle
                  id="report-list-show-all"
                  size="sm"
                  className="reportManagement__showAll"
                  labelText={intl.formatMessage({
                    id: "admin.reports.list.showNotConfigurable",
                  })}
                  hideLabel
                  labelA={intl.formatMessage({
                    id: "admin.reports.list.showNotConfigurable",
                  })}
                  labelB={intl.formatMessage({
                    id: "admin.reports.list.showNotConfigurable",
                  })}
                  toggled={showAll}
                  onToggle={setShowAll}
                />
              </TableToolbarContent>
            </TableToolbar>
            <Table {...getTableProps()} data-testid="report-list">
              <TableHead>
                <TableRow>
                  {columns.map((header) => (
                    <TableHeader
                      key={header.key}
                      {...getHeaderProps({ header })}
                    >
                      {header.header}
                    </TableHeader>
                  ))}
                </TableRow>
              </TableHead>
              <TableBody>
                {rows.map((row) => {
                  const report = byId[row.id];
                  return (
                    <React.Fragment key={row.id}>
                      <TableRow data-testid={`report-${row.id}`}>
                        <TableCell>{report.name}</TableCell>
                        <TableCell>
                          <Tag type="gray" size="sm">
                            {report.category}
                          </Tag>
                        </TableCell>
                        <TableCell>
                          {report.configurable ? (
                            <Tag type="gray" size="sm">
                              <FormattedMessage id="admin.reports.source.shipped" />
                            </Tag>
                          ) : (
                            <span className="cds--label">
                              <FormattedMessage id="admin.reports.source.managedInCode" />
                            </span>
                          )}
                        </TableCell>
                        <TableCell>
                          {report.configurable && (
                            <Button
                              kind="ghost"
                              size="sm"
                              disabled={openId === row.id}
                              aria-label={intl.formatMessage(
                                { id: "admin.reports.list.edit" },
                                { report: report.name },
                              )}
                              onClick={() => {
                                setNotice(null);
                                setOpenId(row.id);
                              }}
                            >
                              <FormattedMessage id="label.button.edit" />
                            </Button>
                          )}
                        </TableCell>
                      </TableRow>
                      {openId === row.id && (
                        <TableRow className="reportManagement__openRow">
                          <TableCell colSpan={columns.length}>
                            <PatientReportSettings onClose={close} />
                          </TableCell>
                        </TableRow>
                      )}
                    </React.Fragment>
                  );
                })}
                {rows.length === 0 && (
                  <TableRow>
                    <TableCell colSpan={columns.length}>
                      <FormattedMessage id="admin.reports.list.empty" />
                    </TableCell>
                  </TableRow>
                )}
              </TableBody>
            </Table>
          </TableContainer>
        )}
      </DataTable>
      {!showAll && hidden > 0 && (
        <p
          className="cds--form__helper-text reportManagement__hiddenCount"
          data-testid="report-list-hidden"
        >
          <FormattedMessage
            id="admin.reports.list.hiddenCount"
            values={{ count: hidden }}
          />
        </p>
      )}
    </>
  );
}
