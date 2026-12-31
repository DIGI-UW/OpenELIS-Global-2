import React, { useCallback, useEffect, useRef, useState } from "react";
import {
  Button,
  InlineLoading,
  InlineNotification,
  Link,
  Modal,
  Stack,
  TextArea,
  TextInput,
} from "@carbon/react";
import { FormattedMessage, useIntl } from "react-intl";
import { Prompt, useHistory } from "react-router-dom";
import { getFromOpenElisServer } from "../../utils/Utils";
import useUnsavedChangesGuard from "../../caseView/useUnsavedChangesGuard";
import ImageSlot from "./ImageSlot";
import {
  HEADER_LINES,
  KEEPS_YOURS,
  LEFT_LOGO,
  MAX_VALUE_LENGTH,
  RIGHT_LOGO,
  SIGNATURE,
  SITE_INFO,
  failureText,
  loadSettings,
  saveInOrder,
  withoutSaved,
} from "./printSettings";

export const ACCREDITATION_PAGE = "/qa/qms/accreditation";
export const HISTORY_PAGE =
  "/qa/qms/audit-trail?type=system&entityType=site_information";

const LINE_IDS = {
  SiteName: "siteName",
  labDirectorName: "directorName",
  labDirectorTitle: "directorTitle",
  "lab director": "otherReportsDirector",
  "additional site info": "siteInfo",
};

const ACTIVE_STATUSES = ["ACTIVE", "EXPIRING"];

/**
 * The accrediting bodies in force, by name, or null when this user may not
 * read them.
 */
const loadActiveBodies = () =>
  new Promise((resolve) =>
    getFromOpenElisServer("/rest/accreditation/bodies", (bodies) =>
      resolve(
        Array.isArray(bodies)
          ? bodies
              .filter(
                (body) =>
                  body.active !== false &&
                  ACTIVE_STATUSES.includes(body.status),
              )
              .map((body) => body.name)
          : null,
      ),
    ),
  );

/**
 * The open Patient Status Report row of Report Management (RM-7 to RM-11,
 * RM-19): the report's images, which save at once, its header lines, saved
 * together with Save, the accrediting bodies it names, and a link to the
 * history of these settings. Closing the row, following one of its links,
 * leaving through the menu or reloading with unsaved header lines asks first.
 * A line someone else saved meanwhile keeps the text typed here and shows
 * theirs under it, so a second Save is a deliberate choice (AS-26, AS-43):
 * after a refused save every edited line not yet saved is compared with the
 * version reloaded, so each one changed elsewhere is marked, not only the
 * line the server refused.
 */
export default function PatientReportSettings({ onClose }) {
  const intl = useIntl();
  const history = useHistory();
  const [stored, setStored] = useState(null);
  const [loadFailed, setLoadFailed] = useState(false);
  const [draft, setDraft] = useState({});
  const [saving, setSaving] = useState(false);
  const [notice, setNotice] = useState(null);
  const [leaving, setLeaving] = useState(null);
  const [bodies, setBodies] = useState(undefined);
  const [meanwhile, setMeanwhile] = useState({});
  const open = useRef(true);
  const discarded = useRef(false);

  const reload = useCallback(
    () =>
      loadSettings(HEADER_LINES).then(
        (settings) => {
          if (open.current) {
            setStored(settings);
            setLoadFailed(false);
          }
          return settings;
        },
        () => {
          if (open.current) {
            setLoadFailed(true);
          }
          return null;
        },
      ),
    [],
  );

  useEffect(() => {
    open.current = true;
    reload();
    loadActiveBodies().then((names) => open.current && setBodies(names));
    return () => {
      open.current = false;
    };
  }, [reload]);

  const lines = HEADER_LINES.filter((name) => stored?.[name]);

  const valueOf = (name) =>
    Object.prototype.hasOwnProperty.call(draft, name)
      ? draft[name]
      : stored?.[name]?.value;

  const changed = lines.filter((name) => valueOf(name) !== stored[name].value);

  useUnsavedChangesGuard(changed.length > 0);

  const labelOf = (name) =>
    intl.formatMessage({ id: `admin.reports.patient.line.${LINE_IDS[name]}` });

  const edit = (name, value) => {
    setNotice(null);
    setDraft((previous) => ({ ...previous, [name]: value }));
  };

  const save = async () => {
    setSaving(true);
    setNotice(null);
    const before = stored;
    const { saved, failure } = await saveInOrder(changed, stored, valueOf);
    if (!open.current) {
      return;
    }
    if (!failure) {
      setSaving(false);
      onClose(
        intl.formatMessage(
          { id: "admin.reports.patient.saved" },
          { count: saved.length, total: lines.length },
        ),
      );
      return;
    }
    setDraft((previous) => withoutSaved(previous, saved, null));
    const fresh = await reload();
    const savedNames = saved.map((entry) => entry.name);
    const changedElsewhere = changed.filter(
      (name) =>
        (failure.status === 409 && name === failure.name) ||
        (!savedNames.includes(name) &&
          fresh?.[name] &&
          (fresh[name].lastupdated !== before[name].lastupdated ||
            fresh[name].value !== before[name].value)),
    );
    if (open.current && changedElsewhere.length > 0) {
      setMeanwhile((previous) => ({
        ...previous,
        ...Object.fromEntries(changedElsewhere.map((name) => [name, true])),
      }));
    }
    if (open.current) {
      setNotice(failureText(intl, failure, saved, labelOf, KEEPS_YOURS));
      setSaving(false);
    }
  };

  const go = (to) => {
    if (!to) {
      onClose(null);
      return;
    }
    discarded.current = true;
    history.push(to);
  };

  const leave = (to) => {
    if (changed.length > 0) {
      setLeaving({ to });
      return;
    }
    go(to);
  };

  const followLink = (event) => {
    event.preventDefault();
    leave(event.currentTarget.getAttribute("href"));
  };

  const field = (name) => {
    const theirs =
      meanwhile[name] && valueOf(name) !== stored[name].value
        ? stored[name].value
        : null;
    const props = {
      id: `report-line-${LINE_IDS[name]}`,
      labelText: labelOf(name),
      helperText: intl.formatMessage({
        id: `admin.reports.patient.line.${LINE_IDS[name]}.help`,
      }),
      warn: theirs !== null,
      warnText:
        theirs === null
          ? undefined
          : intl.formatMessage(
              {
                id: theirs
                  ? "admin.reports.patient.line.meanwhile"
                  : "admin.reports.patient.line.meanwhileEmpty",
              },
              { value: theirs },
            ),
      value: valueOf(name) ?? "",
      maxLength: MAX_VALUE_LENGTH,
      disabled: saving,
      onChange: (event) => edit(name, event.target.value),
    };
    return name === SITE_INFO ? (
      <TextArea key={name} rows={2} {...props} />
    ) : (
      <TextInput key={name} {...props} />
    );
  };

  return (
    <div
      className="reportManagement__patientRow"
      data-testid="patient-report-settings"
    >
      <Prompt
        when={changed.length > 0}
        message={() =>
          discarded.current ||
          intl.formatMessage({ id: "admin.reports.patient.discard.body" })
        }
      />
      <Stack gap={7}>
        <section aria-labelledby="patient-report-images">
          <h5 id="patient-report-images">
            <FormattedMessage id="admin.reports.patient.images.title" />
          </h5>
          <div className="reportManagement__images">
            <ImageSlot
              name={LEFT_LOGO}
              shape="square"
              helpId="admin.reports.patient.image.logoHelp"
            />
            <ImageSlot
              name={RIGHT_LOGO}
              shape="square"
              helpId="admin.reports.patient.image.logoHelp"
            />
            <ImageSlot
              name={SIGNATURE}
              shape="wide"
              helpId="admin.reports.patient.image.signatureHelp"
            />
          </div>
        </section>

        <section aria-labelledby="patient-report-lines">
          <h5 id="patient-report-lines">
            <FormattedMessage id="admin.reports.patient.lines.title" />
          </h5>
          {!stored && !loadFailed && (
            <InlineLoading
              description={intl.formatMessage({ id: "loading.description" })}
            />
          )}
          {loadFailed && (
            <InlineNotification
              kind="error"
              lowContrast
              hideCloseButton
              title={intl.formatMessage({
                id: "admin.reports.patient.lines.loadFailed",
              })}
            />
          )}
          {stored && <Stack gap={5}>{lines.map(field)}</Stack>}
        </section>

        <section aria-labelledby="patient-report-accreditation">
          <h5 id="patient-report-accreditation">
            <FormattedMessage id="admin.reports.patient.accreditation.title" />
          </h5>
          <div
            className="reportManagement__bodies"
            data-testid="patient-report-bodies"
          >
            {bodies === undefined && (
              <InlineLoading
                description={intl.formatMessage({
                  id: "loading.description",
                })}
              />
            )}
            {Array.isArray(bodies) && bodies.length > 0 && (
              <FormattedMessage
                id="admin.reports.patient.accreditation.bodies"
                values={{ names: bodies.join(", ") }}
              />
            )}
            {Array.isArray(bodies) && bodies.length === 0 && (
              <FormattedMessage id="admin.reports.patient.accreditation.none" />
            )}
            {bodies === null && (
              <FormattedMessage id="admin.reports.patient.accreditation.unknown" />
            )}
          </div>
          <Link href={ACCREDITATION_PAGE} onClick={followLink}>
            <FormattedMessage id="admin.reports.patient.accreditation.manage" />
          </Link>
        </section>

        <section aria-labelledby="patient-report-signatures">
          <h5 id="patient-report-signatures">
            <FormattedMessage id="admin.reports.patient.signatures.title" />
          </h5>
          <p>
            <FormattedMessage id="admin.reports.patient.signatures.placeholder" />
          </p>
        </section>

        {notice && (
          <InlineNotification
            kind="error"
            lowContrast
            role="alert"
            title={notice}
            onClose={() => setNotice(null)}
          />
        )}
        <div className="reportManagement__rowActions">
          <Button
            size="sm"
            kind="primary"
            disabled={!stored || changed.length === 0 || saving}
            onClick={save}
          >
            {saving ? (
              <InlineLoading
                description={intl.formatMessage({ id: "common.save" })}
              />
            ) : (
              <FormattedMessage id="common.save" />
            )}
          </Button>
          <Button
            size="sm"
            kind="secondary"
            disabled={saving}
            onClick={() => leave(null)}
          >
            <FormattedMessage id="label.button.cancel" />
          </Button>
        </div>
        <Link href={HISTORY_PAGE} onClick={followLink}>
          <FormattedMessage id="admin.reports.patient.history" />
        </Link>
      </Stack>
      <Modal
        open={leaving !== null}
        danger
        size="xs"
        modalHeading={intl.formatMessage({
          id: "admin.reports.patient.discard.title",
        })}
        primaryButtonText={intl.formatMessage({
          id: "admin.reports.patient.discard.confirm",
        })}
        secondaryButtonText={intl.formatMessage({
          id: "admin.reports.patient.discard.keep",
        })}
        onRequestClose={() => setLeaving(null)}
        onRequestSubmit={() => {
          const { to } = leaving;
          setLeaving(null);
          go(to);
        }}
      >
        <p>
          <FormattedMessage id="admin.reports.patient.discard.body" />
        </p>
      </Modal>
    </div>
  );
}
