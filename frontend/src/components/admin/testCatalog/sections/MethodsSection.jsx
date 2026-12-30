import React, { useCallback, useEffect, useRef, useState } from "react";
import { FormattedMessage, useIntl } from "react-intl";
import {
  Button,
  ComboBox,
  DatePickerInput,
  InlineNotification,
  Modal,
  RadioButton,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableHeader,
  TableRow,
  TextInput,
  Toggle,
} from "@carbon/react";
import { DatePicker } from "../../../common/DatePicker";
import { Add, TrashCan } from "@carbon/icons-react";
import {
  getFromOpenElisServer,
  postToOpenElisServerJsonResponse,
  deleteFromOpenElisServer,
  patchToOpenElisServerJsonResponse,
} from "../../../utils/Utils";
import { requestFailed } from "../../../utils/requestOutcome";
import { clearMethodChoices } from "../../../resultPage/unified/methodChoices";

const CODE_REGEX = /^[A-Z0-9-]{2,16}$/;
const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/;

const failureMessageKey = (res, conflictKey) => {
  const status = res && res.status;
  if (status === 409) {
    return conflictKey;
  }
  if (status === 400 || status === 422) {
    return "admin.testCatalog.methods.error.invalidRequest";
  }
  return "admin.testCatalog.methods.error.server";
};

export default function MethodsSection({ testId }) {
  const intl = useIntl();

  const [links, setLinks] = useState([]);
  const [allMethods, setAllMethods] = useState([]);
  const [inactiveMethodIds, setInactiveMethodIds] = useState(new Set());
  const [allTests, setAllTests] = useState([]);
  const mounted = useRef(true);
  const [notification, setNotification] = useState(null);

  // Link Method modal state
  const [linkModalOpen, setLinkModalOpen] = useState(false);
  const [linkMethodId, setLinkMethodId] = useState("");
  const [linkEffectiveDate, setLinkEffectiveDate] = useState("");
  const [linkIsDefault, setLinkIsDefault] = useState(false);

  // Inline create state
  const [showInlineCreate, setShowInlineCreate] = useState(false);
  const [createNameEn, setCreateNameEn] = useState("");
  const [createNameFr, setCreateNameFr] = useState("");
  const [createCode, setCreateCode] = useState("");
  const [createEffectiveDate, setCreateEffectiveDate] = useState("");
  const [createIsDefault, setCreateIsDefault] = useState(false);
  const [codeError, setCodeError] = useState("");

  // Copy from test state
  const [copyTestId, setCopyTestId] = useState("");
  // Remounts the picker after a copy: Carbon's ComboBox keeps its own
  // selection when selectedItem returns to null, so picking the same test
  // again would not fire onChange.
  const [copyPickerKey, setCopyPickerKey] = useState(0);

  const loadLinks = useCallback(() => {
    if (!testId) return;
    clearMethodChoices();
    getFromOpenElisServer(`/rest/test/${testId}/methods`, (res) => {
      if (mounted.current) setLinks(Array.isArray(res) ? res : []);
    });
  }, [testId]);

  const loadAllMethods = useCallback(() => {
    getFromOpenElisServer("/rest/displayList/METHODS", (res) => {
      if (mounted.current) setAllMethods(Array.isArray(res) ? res : []);
    });
    getFromOpenElisServer("/rest/displayList/METHODS_INACTIVE", (res) => {
      if (mounted.current) {
        setInactiveMethodIds(
          new Set((Array.isArray(res) ? res : []).map((m) => m.id)),
        );
      }
    });
  }, []);

  useEffect(() => {
    mounted.current = true;
    loadLinks();
    loadAllMethods();
    getFromOpenElisServer("/rest/test-list", (res) => {
      if (mounted.current) setAllTests(Array.isArray(res) ? res : []);
    });
    return () => {
      mounted.current = false;
    };
  }, [loadLinks, loadAllMethods]);

  const linkedMethodIds = new Set(links.map((l) => l.methodId));
  const availableMethods = allMethods
    .filter((m) => !linkedMethodIds.has(m.id) && !inactiveMethodIds.has(m.id))
    .sort((a, b) =>
      (a.value || "").localeCompare(b.value || "", undefined, {
        sensitivity: "base",
      }),
    );
  const otherTests = allTests.filter((t) => t.id !== testId);

  const notify = (kind, titleKey, values) => {
    setNotification({ kind, titleKey, values });
    if (kind === "success") {
      setTimeout(() => setNotification(null), 4000);
    }
  };

  // ── Link existing method ──────────────────────────────────────────────────

  const handleLinkSubmit = () => {
    if (!linkMethodId || !linkEffectiveDate) return;
    postToOpenElisServerJsonResponse(
      `/rest/test/${testId}/methods`,
      JSON.stringify({
        methodId: linkMethodId,
        isDefault: linkIsDefault,
        effectiveDate: linkEffectiveDate,
      }),
      (res) => {
        if (requestFailed(res)) {
          setLinkModalOpen(false);
          notify(
            "error",
            failureMessageKey(
              res,
              "admin.testCatalog.methods.error.duplicateLink",
            ),
          );
          loadLinks();
          return;
        }
        setLinkModalOpen(false);
        setLinkMethodId("");
        setLinkEffectiveDate("");
        setLinkIsDefault(false);
        loadLinks();
        notify("success", "admin.testCatalog.methods.linked");
      },
    );
  };

  // ── Inline create & link ──────────────────────────────────────────────────

  const validateCode = (val) => {
    const upper = val.toUpperCase();
    if (!CODE_REGEX.test(upper)) {
      setCodeError(
        intl.formatMessage({
          id: "admin.testCatalog.methods.error.codeFormat",
        }),
      );
      return false;
    }
    setCodeError("");
    return true;
  };

  const handleInlineCreate = () => {
    if (!createNameEn || !createNameFr || !createEffectiveDate) return;
    if (!validateCode(createCode)) return;
    postToOpenElisServerJsonResponse(
      `/rest/test/${testId}/methods/inline-create`,
      JSON.stringify({
        nameEnglish: createNameEn,
        nameFrench: createNameFr,
        code: createCode.toUpperCase(),
        isDefault: createIsDefault,
        effectiveDate: createEffectiveDate,
      }),
      (res) => {
        if (requestFailed(res)) {
          const nameTaken = res && res.status === 409 && res.field === "name";
          const messageKey = failureMessageKey(
            res,
            nameTaken
              ? "admin.testCatalog.methods.error.duplicateName"
              : "admin.testCatalog.methods.error.duplicateCode",
          );
          if (res && res.status === 409 && !nameTaken) {
            setCodeError(intl.formatMessage({ id: messageKey }));
          }
          notify("error", messageKey);
          return;
        }
        setShowInlineCreate(false);
        setCreateNameEn("");
        setCreateNameFr("");
        setCreateCode("");
        setCreateEffectiveDate("");
        setCreateIsDefault(false);
        loadLinks();
        loadAllMethods();
        notify("success", "admin.testCatalog.methods.created");
      },
    );
  };

  // ── Default toggle ────────────────────────────────────────────────────────

  const handleSetDefault = (linkId) => {
    const link = links.find((l) => l.id === linkId);
    if (!link) return;
    patchToOpenElisServerJsonResponse(
      `/rest/test/${testId}/methods/${linkId}`,
      JSON.stringify({ isDefault: true, effectiveDate: link.effectiveDate }),
      () => loadLinks(),
    );
  };

  // ── Remove link ───────────────────────────────────────────────────────────

  const handleRemove = (linkId) => {
    deleteFromOpenElisServer(
      `/rest/test/${testId}/methods/${linkId}`,
      (status) => {
        if (status >= 200 && status < 300) {
          setNotification(null);
        } else {
          notify("error", "admin.testCatalog.methods.error.removeFailed");
        }
        loadLinks();
      },
    );
  };

  // ── Copy from test ────────────────────────────────────────────────────────

  const handleCopyFromTest = () => {
    if (!copyTestId) return;
    const source = otherTests.find((t) => t.id === copyTestId);
    const sourceName = source ? source.value : "";
    const linkedBefore = new Set(links.map((l) => l.methodId));
    postToOpenElisServerJsonResponse(
      `/rest/test/${testId}/methods/copyFrom/${copyTestId}`,
      JSON.stringify({}),
      (res) => {
        if (requestFailed(res) || !Array.isArray(res)) {
          notify(
            "error",
            failureMessageKey(res, "admin.testCatalog.methods.error.server"),
          );
          return;
        }
        setCopyTestId("");
        setCopyPickerKey((k) => k + 1);
        setLinks(res);
        const copied = res.filter((l) => !linkedBefore.has(l.methodId)).length;
        if (copied === 0) {
          notify("info", "admin.testCatalog.methods.copyNothing", {
            source: sourceName,
          });
        } else {
          notify("success", "admin.testCatalog.methods.copied", {
            count: copied,
            source: sourceName,
          });
        }
      },
    );
  };

  // ─────────────────────────────────────────────────────────────────────────

  return (
    <div
      className="methods-section"
      data-testid="methods-section"
      style={{ marginTop: "1rem" }}
    >
      <h5>
        <FormattedMessage id="admin.testCatalog.methods.title" />
      </h5>

      {notification && (
        <InlineNotification
          kind={notification.kind}
          title={intl.formatMessage(
            { id: notification.titleKey },
            notification.values,
          )}
          onClose={() => setNotification(null)}
          style={{ marginBottom: "0.5rem" }}
        />
      )}

      {/* Linked methods table */}
      <TableContainer>
        <Table size="sm" useZebraStyles>
          <TableHead>
            <TableRow>
              <TableHeader>
                <FormattedMessage id="admin.testCatalog.methods.column.name" />
              </TableHeader>
              <TableHeader>
                <FormattedMessage id="admin.testCatalog.methods.column.code" />
              </TableHeader>
              <TableHeader>
                <FormattedMessage id="admin.testCatalog.methods.column.default" />
              </TableHeader>
              <TableHeader>
                <FormattedMessage id="admin.testCatalog.methods.column.effectiveDate" />
              </TableHeader>
              <TableHeader>
                <FormattedMessage id="admin.testCatalog.methods.column.actions" />
              </TableHeader>
            </TableRow>
          </TableHead>
          <TableBody>
            {links.length === 0 ? (
              <TableRow>
                <TableCell colSpan={5}>
                  <FormattedMessage id="admin.testCatalog.methods.empty" />
                </TableCell>
              </TableRow>
            ) : (
              links.map((link) => (
                <TableRow key={link.id}>
                  <TableCell>{link.methodName}</TableCell>
                  <TableCell>{link.methodCode || "—"}</TableCell>
                  <TableCell>
                    <RadioButton
                      id={`default-${link.id}`}
                      labelText=""
                      checked={link.isDefault}
                      onChange={() => handleSetDefault(link.id)}
                    />
                  </TableCell>
                  <TableCell>{link.effectiveDate}</TableCell>
                  <TableCell>
                    <Button
                      kind="ghost"
                      size="sm"
                      renderIcon={TrashCan}
                      iconDescription={intl.formatMessage({
                        id: "admin.testCatalog.methods.action.remove",
                      })}
                      hasIconOnly
                      onClick={() => handleRemove(link.id)}
                    />
                  </TableCell>
                </TableRow>
              ))
            )}
          </TableBody>
        </Table>
      </TableContainer>

      {/* Action buttons */}
      <div
        style={{
          display: "flex",
          gap: "0.5rem",
          marginTop: "0.75rem",
          flexWrap: "wrap",
        }}
      >
        <Button
          kind="tertiary"
          size="sm"
          renderIcon={Add}
          onClick={() => setLinkModalOpen(true)}
          disabled={availableMethods.length === 0}
        >
          <FormattedMessage id="admin.testCatalog.methods.btn.linkMethod" />
        </Button>
        <Button
          kind="tertiary"
          size="sm"
          renderIcon={Add}
          onClick={() => setShowInlineCreate((v) => !v)}
        >
          <FormattedMessage id="admin.testCatalog.methods.btn.createMethod" />
        </Button>
      </div>

      {/* Inline create form */}
      {showInlineCreate && (
        <div
          style={{
            border: "1px solid #e0e0e0",
            borderRadius: "4px",
            padding: "1rem",
            marginTop: "0.75rem",
            display: "grid",
            gridTemplateColumns: "1fr 1fr",
            gap: "0.75rem",
          }}
        >
          <TextInput
            id="inline-name-en"
            labelText={intl.formatMessage({
              id: "admin.testCatalog.methods.inline.nameEnglish",
            })}
            value={createNameEn}
            maxLength={20}
            onChange={(e) => setCreateNameEn(e.target.value)}
          />
          <TextInput
            id="inline-name-fr"
            labelText={intl.formatMessage({
              id: "admin.testCatalog.methods.inline.nameFrench",
            })}
            value={createNameFr}
            onChange={(e) => setCreateNameFr(e.target.value)}
          />
          <TextInput
            id="inline-code"
            labelText={intl.formatMessage({
              id: "admin.testCatalog.methods.inline.code",
            })}
            helperText={intl.formatMessage({
              id: "admin.testCatalog.methods.inline.codeHint",
            })}
            invalid={!!codeError}
            invalidText={codeError}
            value={createCode}
            onChange={(e) => {
              setCreateCode(e.target.value.toUpperCase());
              if (codeError) validateCode(e.target.value);
            }}
          />
          <DatePicker
            dateFormat="Y-m-d"
            datePickerType="single"
            onChange={([date]) => {
              if (date) {
                const d = new Date(date);
                setCreateEffectiveDate(
                  `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`,
                );
              }
            }}
          >
            <DatePickerInput
              id="inline-effective-date"
              placeholder={intl.formatMessage({ id: "label.dateMask.isoDate" })}
              onChange={(event) => {
                const typed = event.target.value.trim();
                setCreateEffectiveDate(ISO_DATE.test(typed) ? typed : "");
              }}
              labelText={intl.formatMessage({
                id: "admin.testCatalog.methods.effectiveDate.label",
              })}
            />
          </DatePicker>
          <div
            style={{
              display: "flex",
              alignItems: "flex-end",
              gap: "1rem",
              gridColumn: "span 2",
            }}
          >
            <Toggle
              id="inline-default"
              labelText={intl.formatMessage({
                id: "admin.testCatalog.methods.default.label",
              })}
              toggled={createIsDefault}
              onToggle={(v) => setCreateIsDefault(v)}
              size="sm"
            />
            <Button
              kind="primary"
              size="sm"
              onClick={handleInlineCreate}
              disabled={
                !createNameEn ||
                !createNameFr ||
                !createCode ||
                !createEffectiveDate
              }
            >
              <FormattedMessage id="admin.testCatalog.methods.inline.createAndLink" />
            </Button>
            <Button
              kind="ghost"
              size="sm"
              onClick={() => setShowInlineCreate(false)}
            >
              <FormattedMessage id="label.button.cancel" />
            </Button>
          </div>
        </div>
      )}

      {/* Copy from Test */}
      <div
        style={{
          display: "flex",
          gap: "0.5rem",
          alignItems: "flex-end",
          marginTop: "1rem",
        }}
      >
        <ComboBox
          key={`copy-from-test-${copyPickerKey}`}
          id="copy-from-test"
          titleText={intl.formatMessage({
            id: "admin.testCatalog.methods.copyFromTest.label",
          })}
          placeholder={intl.formatMessage({
            id: "admin.testCatalog.methods.copyFromTest.placeholder",
          })}
          items={otherTests}
          itemToString={(item) => (item ? item.value : "")}
          shouldFilterItem={({ item, inputValue }) =>
            !inputValue ||
            (item?.value || "").toLowerCase().includes(inputValue.toLowerCase())
          }
          selectedItem={otherTests.find((t) => t.id === copyTestId) || null}
          onChange={({ selectedItem }) => setCopyTestId(selectedItem?.id || "")}
          style={{ minWidth: "260px" }}
        />
        <Button
          kind="secondary"
          size="sm"
          onClick={handleCopyFromTest}
          disabled={!copyTestId}
        >
          <FormattedMessage id="admin.testCatalog.methods.btn.copyFromTest" />
        </Button>
      </div>

      {/* Link Method modal */}
      <Modal
        open={linkModalOpen}
        modalHeading={intl.formatMessage({
          id: "admin.testCatalog.methods.modal.link.title",
        })}
        primaryButtonText={intl.formatMessage({
          id: "admin.testCatalog.methods.btn.linkMethod",
        })}
        secondaryButtonText={intl.formatMessage({ id: "label.button.cancel" })}
        primaryButtonDisabled={!linkMethodId || !linkEffectiveDate}
        onRequestSubmit={handleLinkSubmit}
        onRequestClose={() => setLinkModalOpen(false)}
        onSecondarySubmit={() => setLinkModalOpen(false)}
      >
        {availableMethods.length === 0 ? (
          <p>
            <FormattedMessage id="admin.testCatalog.methods.modal.link.noAvailable" />
          </p>
        ) : (
          <div
            style={{ display: "flex", flexDirection: "column", gap: "1rem" }}
          >
            <ComboBox
              id="link-method-select"
              titleText={intl.formatMessage({
                id: "admin.testCatalog.methods.modal.link.selectPlaceholder",
              })}
              items={availableMethods}
              itemToString={(item) => (item ? item.value : "")}
              onChange={({ selectedItem }) =>
                setLinkMethodId(selectedItem?.id || "")
              }
            />
            <DatePicker
              dateFormat="Y-m-d"
              datePickerType="single"
              onChange={([date]) => {
                if (date) {
                  const d = new Date(date);
                  setLinkEffectiveDate(
                    `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`,
                  );
                }
              }}
            >
              <DatePickerInput
                id="link-effective-date"
                placeholder={intl.formatMessage({
                  id: "label.dateMask.isoDate",
                })}
                onChange={(event) => {
                  const typed = event.target.value.trim();
                  setLinkEffectiveDate(ISO_DATE.test(typed) ? typed : "");
                }}
                labelText={intl.formatMessage({
                  id: "admin.testCatalog.methods.effectiveDate.label",
                })}
              />
            </DatePicker>
            <Toggle
              id="link-default"
              labelText={intl.formatMessage({
                id: "admin.testCatalog.methods.default.label",
              })}
              toggled={linkIsDefault}
              onToggle={(v) => setLinkIsDefault(v)}
              size="sm"
            />
          </div>
        )}
      </Modal>
    </div>
  );
}
