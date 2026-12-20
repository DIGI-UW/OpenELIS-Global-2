import React, { useState } from "react";
import { FormattedMessage, useIntl } from "react-intl";
import {
  Button,
  Column,
  FileUploaderDropContainer,
  Grid,
  InlineLoading,
  InlineNotification,
  ListItem,
  Modal,
  RadioButton,
  RadioButtonGroup,
  RadioTile,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  Tag,
  Tile,
  TileGroup,
  UnorderedList,
} from "@carbon/react";
import { Download, WarningAltFilled } from "@carbon/icons-react";
import config from "../../../../config.json";
import {
  downloadBlob,
  postToOpenElisServerFormDataJsonResponse,
} from "../../../utils/Utils";
import { requestFailed, serverMessage } from "../../../utils/requestOutcome";

const OUTCOME_TAG = {
  new: "green",
  updated: "blue",
  unchanged: "gray",
  skipped: "cool-gray",
  rejected: "red",
  skippedTests: "warm-gray",
};

const COUNT_KEYS = [
  "new",
  "updated",
  "unchanged",
  "skipped",
  "rejected",
  "skippedTests",
];

const sendImport = (path, file, mode) =>
  new Promise((resolve, reject) => {
    const formData = new FormData();
    formData.append("file", file);
    formData.append("mode", mode);
    postToOpenElisServerFormDataJsonResponse(path, formData, (response) => {
      if (requestFailed(response) || !response || !response.counts) {
        const error = new Error(
          (response && (serverMessage(response) || response.error)) || "",
        );
        error.messageId = "error.labUnit.importExport.unreadable";
        reject(error);
        return;
      }
      resolve(response);
    });
  });

/**
 * OGC-189 M5b: Lab Units Import / Export section modeled on Locations
 * ImportExportView.
 *
 * Flow: upload a JSON or CSV file, run a server-side preview that writes
 * nothing, review diffs/rejections/skipped tests, then confirm & apply.
 */
function ImportExportSection({ onImportApplied }) {
  const intl = useIntl();

  // Export state
  const [exportFormat, setExportFormat] = useState("json");
  const [exportScope, setExportScope] = useState("config");
  const [exporting, setExporting] = useState(false);
  const [exportError, setExportError] = useState(null);

  // Import state
  const [file, setFile] = useState(null);
  const [mode, setMode] = useState("both");
  const [stage, setStage] = useState("setup");
  const [plan, setPlan] = useState(null);
  const [confirming, setConfirming] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);

  const outcomeLabel = (key) =>
    intl.formatMessage({ id: `label.labUnit.importExport.outcome.${key}` });

  const handleExport = async () => {
    setExporting(true);
    setExportError(null);
    try {
      const url = `${config.serverBaseUrl}/rest/lab-units-management/export?format=${exportFormat}&scope=${exportScope}`;
      const response = await fetch(url, { credentials: "include" });
      if (!response.ok) {
        setExportError(
          intl.formatMessage(
            { id: "error.labUnit.importExport.exportFailed" },
            { status: response.status },
          ),
        );
        return;
      }
      const blob = await response.blob();
      downloadBlob(blob, `lab-units-${exportScope}.${exportFormat}`);
    } catch (e) {
      setExportError(e.message);
    } finally {
      setExporting(false);
    }
  };

  const handleAddFiles = (_event, { addedFiles }) => {
    if (addedFiles && addedFiles.length > 0) {
      setFile(addedFiles[0]);
      setPlan(null);
      setStage("setup");
      setError(null);
    }
  };

  const handlePreview = () => {
    if (!file) {
      return;
    }
    setBusy(true);
    setError(null);
    sendImport("/rest/lab-units-management/import/preview", file, mode)
      .then((loaded) => {
        setPlan(loaded);
        setStage("preview");
      })
      .catch((e) => {
        setError(
          e.message ||
            intl.formatMessage({
              id: e.messageId || "error.labUnit.importExport.unreadable",
            }),
        );
      })
      .finally(() => setBusy(false));
  };

  const handleApply = () => {
    if (!file) {
      return;
    }
    setBusy(true);
    setError(null);
    sendImport("/rest/lab-units-management/import/apply", file, mode)
      .then((result) => {
        setPlan(result);
        setConfirming(false);
        setStage("done");
        if (onImportApplied) {
          onImportApplied();
        }
      })
      .catch((e) => {
        setError(
          e.message ||
            intl.formatMessage({
              id: e.messageId || "error.labUnit.importExport.unreadable",
            }),
        );
        setConfirming(false);
      })
      .finally(() => setBusy(false));
  };

  const counts = plan ? plan.counts || {} : {};
  const rows = plan ? plan.rows || [] : [];
  const planErrors = plan ? plan.errors || [] : [];
  const skippedTestsCount = counts.skippedTests || 0;
  const applicableCount = (counts.new || 0) + (counts.updated || 0);

  return (
    <Stack gap={6}>
      {/* Export Tile */}
      <Tile>
        <Stack gap={4}>
          <h4>
            <FormattedMessage id="heading.labUnit.importExport.export" />
          </h4>
          <p style={{ fontSize: "14px", color: "var(--cds-text-secondary)" }}>
            <FormattedMessage id="label.labUnit.importExport.export.intro" />
          </p>
          {exportError && (
            <InlineNotification
              kind="error"
              lowContrast
              title=""
              subtitle={exportError}
              onCloseButtonClick={() => setExportError(null)}
            />
          )}
          <Grid>
            <Column lg={4} md={4} sm={4}>
              <RadioButtonGroup
                legendText={intl.formatMessage({
                  id: "label.labUnit.importExport.export.format",
                })}
                name="lu-export-format"
                valueSelected={exportFormat}
                onChange={setExportFormat}
                orientation="horizontal"
              >
                <RadioButton
                  id="lu-export-format-json"
                  value="json"
                  labelText={intl.formatMessage({
                    id: "label.labUnit.importExport.export.format.json",
                  })}
                />
                <RadioButton
                  id="lu-export-format-csv"
                  value="csv"
                  labelText={intl.formatMessage({
                    id: "label.labUnit.importExport.export.format.csv",
                  })}
                />
              </RadioButtonGroup>
            </Column>
            <Column lg={8} md={4} sm={4}>
              <RadioButtonGroup
                legendText={intl.formatMessage({
                  id: "label.labUnit.importExport.export.scope",
                })}
                name="lu-export-scope"
                valueSelected={exportScope}
                onChange={setExportScope}
                orientation="vertical"
              >
                <RadioButton
                  id="lu-export-scope-config"
                  value="config"
                  labelText={intl.formatMessage({
                    id: "label.labUnit.importExport.export.scope.config",
                  })}
                />
                <RadioButton
                  id="lu-export-scope-with-tests"
                  value="with_tests"
                  labelText={intl.formatMessage({
                    id: "label.labUnit.importExport.export.scope.with_tests",
                  })}
                />
                <RadioButton
                  id="lu-export-scope-full"
                  value="full"
                  labelText={intl.formatMessage({
                    id: "label.labUnit.importExport.export.scope.full",
                  })}
                />
              </RadioButtonGroup>
            </Column>
          </Grid>
          <div>
            <Button
              kind="tertiary"
              size="md"
              renderIcon={Download}
              disabled={exporting}
              onClick={handleExport}
            >
              <FormattedMessage id="button.labUnit.importExport.download" />
            </Button>
          </div>
        </Stack>
      </Tile>

      {/* Import Tile */}
      <Tile>
        <Stack gap={5}>
          <h4>
            <FormattedMessage id="heading.labUnit.importExport.import" />
          </h4>

          {error && (
            <InlineNotification
              kind="error"
              lowContrast
              title=""
              subtitle={intl.formatMessage(
                { id: "error.labUnit.importExport.failed" },
                { reason: error },
              )}
              onCloseButtonClick={() => setError(null)}
            />
          )}

          {stage === "setup" && (
            <>
              <div>
                <FileUploaderDropContainer
                  accept={[".json", ".csv"]}
                  labelText={intl.formatMessage({
                    id: "label.labUnit.importExport.import.drop",
                  })}
                  onAddFiles={handleAddFiles}
                />
                {file && (
                  <Stack
                    orientation="horizontal"
                    gap={4}
                    style={{
                      marginTop: "var(--cds-spacing-03)",
                      alignItems: "center",
                    }}
                  >
                    <span>{file.name}</span>
                    <Button
                      kind="ghost"
                      size="sm"
                      onClick={() => {
                        setFile(null);
                        setPlan(null);
                      }}
                    >
                      <FormattedMessage id="button.remove" />
                    </Button>
                  </Stack>
                )}
              </div>

              <div>
                <p
                  style={{
                    fontSize: "12px",
                    color: "var(--cds-text-secondary)",
                    marginBottom: "var(--cds-spacing-03)",
                  }}
                >
                  <FormattedMessage id="label.labUnit.importExport.import.mode" />
                </p>
                <TileGroup
                  name="lu-import-mode"
                  valueSelected={mode}
                  onChange={setMode}
                >
                  <RadioTile value="both" id="lu-import-mode-both">
                    <strong>
                      <FormattedMessage id="label.labUnit.importExport.import.mode.both" />
                    </strong>
                    <p>
                      <FormattedMessage id="help.labUnit.importExport.import.mode.both" />
                    </p>
                  </RadioTile>
                  <RadioTile
                    value="create_only"
                    id="lu-import-mode-create-only"
                  >
                    <strong>
                      <FormattedMessage id="label.labUnit.importExport.import.mode.create_only" />
                    </strong>
                    <p>
                      <FormattedMessage id="help.labUnit.importExport.import.mode.create_only" />
                    </p>
                  </RadioTile>
                  <RadioTile
                    value="update_only"
                    id="lu-import-mode-update-only"
                  >
                    <strong>
                      <FormattedMessage id="label.labUnit.importExport.import.mode.update_only" />
                    </strong>
                    <p>
                      <FormattedMessage id="help.labUnit.importExport.import.mode.update_only" />
                    </p>
                  </RadioTile>
                </TileGroup>
              </div>

              <Stack orientation="horizontal" gap={4}>
                <Button disabled={!file || busy} onClick={handlePreview}>
                  <FormattedMessage id="button.labUnit.importExport.preview" />
                </Button>
                {busy && (
                  <InlineLoading
                    status="active"
                    description={intl.formatMessage({
                      id: "label.labUnit.importExport.working",
                    })}
                  />
                )}
              </Stack>
            </>
          )}

          {stage === "preview" && plan && (
            <>
              {planErrors.map((msg) => (
                <InlineNotification
                  key={msg}
                  kind="error"
                  lowContrast
                  hideCloseButton
                  title=""
                  subtitle={msg}
                />
              ))}

              {skippedTestsCount > 0 && (
                <InlineNotification
                  kind="warning"
                  lowContrast
                  hideCloseButton
                  title=""
                  subtitle={intl.formatMessage(
                    { id: "warning.labUnit.importExport.skippedTests" },
                    { count: skippedTestsCount },
                  )}
                />
              )}

              <InlineNotification
                kind="info"
                lowContrast
                hideCloseButton
                title=""
                subtitle={intl.formatMessage({
                  id: "message.labUnit.importExport.nothingSaved",
                })}
              />

              <Grid condensed>
                {COUNT_KEYS.map((key) => (
                  <Column key={key} lg={2} md={2} sm={2}>
                    <Tile>
                      <div className="cds--type-productive-heading-05">
                        {counts[key] || 0}
                      </div>
                      <div className="cds--label">{outcomeLabel(key)}</div>
                    </Tile>
                  </Column>
                ))}
              </Grid>

              {rows.length > 0 && (
                <Table
                  size="sm"
                  aria-label={intl.formatMessage({
                    id: "label.labUnit.importExport.rows",
                  })}
                >
                  <TableHead>
                    <TableRow>
                      {["line", "outcome", "name", "domain", "detail"].map(
                        (col) => (
                          <TableHeader key={col}>
                            <FormattedMessage
                              id={`label.labUnit.importExport.column.${col}`}
                            />
                          </TableHeader>
                        ),
                      )}
                    </TableRow>
                  </TableHead>
                  <TableBody>
                    {rows.map((row) => (
                      <TableRow key={`${row.line}-${row.name}`}>
                        <TableCell>{row.line}</TableCell>
                        <TableCell>
                          <Tag
                            type={OUTCOME_TAG[row.outcome] || "gray"}
                            size="sm"
                          >
                            {outcomeLabel(row.outcome)}
                          </Tag>
                        </TableCell>
                        <TableCell>{row.name}</TableCell>
                        <TableCell>{row.domain || "-"}</TableCell>
                        <TableCell>
                          <Stack gap={1}>
                            {row.reason && <span>{row.reason}</span>}
                            {(row.diffs || []).length > 0 && (
                              <span>
                                {row.diffs
                                  .map(
                                    (diff) =>
                                      `${diff.field}: ${diff.oldValue || "-"} → ${diff.newValue || "-"}`,
                                  )
                                  .join("; ")}
                              </span>
                            )}
                            {(row.testsToAssign || []).length > 0 && (
                              <span>
                                {intl.formatMessage(
                                  {
                                    id: "label.labUnit.importExport.testsToAssign",
                                  },
                                  { tests: row.testsToAssign.join(", ") },
                                )}
                              </span>
                            )}
                            {(row.skippedTests || []).map((skipped) => (
                              <div
                                key={`${row.line}-${skipped.name}`}
                                style={{
                                  display: "flex",
                                  alignItems: "center",
                                  gap: "var(--cds-spacing-02)",
                                  color: "var(--cds-support-warning)",
                                }}
                              >
                                <WarningAltFilled aria-hidden="true" />
                                <span>
                                  {intl.formatMessage(
                                    {
                                      id: "label.labUnit.importExport.skippedTestItem",
                                    },
                                    {
                                      name: skipped.name,
                                      reason: skipped.reason,
                                    },
                                  )}
                                </span>
                              </div>
                            ))}
                          </Stack>
                        </TableCell>
                      </TableRow>
                    ))}
                  </TableBody>
                </Table>
              )}

              <Stack orientation="horizontal" gap={3}>
                <Button
                  disabled={
                    busy || planErrors.length > 0 || applicableCount === 0
                  }
                  onClick={() => setConfirming(true)}
                >
                  <FormattedMessage id="button.labUnit.importExport.apply" />
                </Button>
                <Button kind="secondary" onClick={() => setStage("setup")}>
                  <FormattedMessage id="button.back" />
                </Button>
              </Stack>
            </>
          )}

          {stage === "done" && plan && (
            <Stack gap={4}>
              <InlineNotification
                kind="success"
                lowContrast
                hideCloseButton
                title=""
                subtitle={intl.formatMessage({
                  id: "message.labUnit.importExport.complete",
                })}
              />
              {skippedTestsCount > 0 && (
                <InlineNotification
                  kind="warning"
                  lowContrast
                  hideCloseButton
                  title=""
                  subtitle={intl.formatMessage(
                    { id: "warning.labUnit.importExport.skippedTests" },
                    { count: skippedTestsCount },
                  )}
                />
              )}
              <p>
                {COUNT_KEYS.map(
                  (key) => `${counts[key] || 0} ${outcomeLabel(key)}`,
                ).join(", ")}
                .
              </p>
              <div>
                <Button
                  kind="secondary"
                  onClick={() => {
                    setFile(null);
                    setPlan(null);
                    setStage("setup");
                  }}
                >
                  <FormattedMessage id="button.labUnit.importExport.startOver" />
                </Button>
              </div>
            </Stack>
          )}
        </Stack>
      </Tile>

      {confirming && (
        <Modal
          open={confirming}
          modalHeading={intl.formatMessage({
            id: "label.labUnit.importExport.confirm.title",
          })}
          primaryButtonText={intl.formatMessage({
            id: "button.labUnit.importExport.apply",
          })}
          secondaryButtonText={intl.formatMessage({ id: "button.cancel" })}
          primaryButtonDisabled={busy}
          onRequestClose={() => setConfirming(false)}
          onRequestSubmit={handleApply}
        >
          {busy && (
            <InlineLoading
              status="active"
              description={intl.formatMessage({
                id: "label.labUnit.importExport.working",
              })}
            />
          )}
          <UnorderedList>
            {COUNT_KEYS.map((key) => (
              <ListItem key={key}>
                {counts[key] || 0} {outcomeLabel(key)}
              </ListItem>
            ))}
          </UnorderedList>
        </Modal>
      )}
    </Stack>
  );
}

export default ImportExportSection;
