import React, { useContext, useState } from "react";
import { useIntl, FormattedMessage } from "react-intl";
import {
  Tile,
  DataTable,
  Table,
  TableHead,
  TableRow,
  TableHeader,
  TableBody,
  TableCell,
  TableExpandHeader,
  TableExpandRow,
  TableExpandedRow,
  Button,
  Tag,
  OverflowMenu,
  OverflowMenuItem,
  InlineNotification,
} from "@carbon/react";
import { useOrderContext } from "../../OrderContext";
import { NotificationContext } from "../../../layout/Layout";
import { NotificationKinds } from "../../../common/CustomNotification";
import { postToOpenElisServerJsonResponse } from "../../../utils/Utils";
import ReferralStatusTag from "./referralStatusTag";
import OrderReferOutForm from "./OrderReferOutForm";
import { isOpenReferral } from "../referralState";

/**
 * The tube's saved referrals not yet dispatched. The row shows the first of
 * them, so a tube still holding one reads Draft and keeps offering Dispatch.
 */
const savedDrafts = (sample) =>
  (sample.referralItems || []).filter(
    (referral) => referral.referralId && referral.referralStatus === "DRAFT",
  );

/**
 * The referral a tube's row shows: its first saved draft, else its first open
 * referral, so a cancelled or rejected one does not hide one still in progress,
 * else its first.
 */
const shownReferral = (sample) =>
  savedDrafts(sample)[0] ||
  (sample.referralItems || []).find(isOpenReferral) ||
  sample.referralItems?.[0] ||
  null;

/**
 * Whether an edit made on the row applies to this referral of the tube. A tube
 * referred as a whole holds one referral per test, in the same state and to
 * the same laboratory as the one the row shows, and those change together. A
 * referral already dispatched while the row shows a draft, or one sent to
 * another laboratory, is left as it is (OGC-1750).
 */
const editedWithRow = (shown, referral) =>
  referral === shown ||
  (Boolean(shown.referralId) &&
    Boolean(referral.referralId) &&
    referral.referralStatus === shown.referralStatus &&
    referral.referredInstituteId === shown.referredInstituteId);

const OrderReferOutSection = () => {
  const intl = useIntl();
  const { samples, setSamples, orderData, loadOrder, labNumber } =
    useOrderContext();
  const { addNotification, setNotificationVisible } =
    useContext(NotificationContext);

  const [expandedSampleId, setExpandedSampleId] = useState(null);
  const [savingSampleId, setSavingSampleId] = useState(null);
  const [bulkOpen, setBulkOpen] = useState(false);

  const referralOrganizations = orderData?.referralOrganizations || [];
  const referralReasons = orderData?.referralReasons || [];

  const closeForm = () => setExpandedSampleId(null);

  /**
   * A referral entered here is staged on its sample and saved with the step's
   * Save, as one transaction with everything else on the step (FR-A5, FR-E5).
   * An edit goes to the referrals the row stands for and keeps the tube's
   * other referrals as they are, so none of them is dropped or overwritten.
   */
  const stageReferral = (sample, formValues) => {
    const shown = shownReferral(sample);
    if (!shown) {
      return {
        ...sample,
        referralItems: [{ ...formValues, pendingSave: true }],
      };
    }
    return {
      ...sample,
      referralItems: sample.referralItems.map((referral) =>
        editedWithRow(shown, referral)
          ? { ...referral, ...formValues, pendingSave: true }
          : referral,
      ),
    };
  };

  const notifyStaged = (count) => {
    addNotification({
      kind: NotificationKinds.success,
      title: intl.formatMessage({ id: "notification.title" }),
      message: intl.formatMessage(
        { id: "label.referOut.staged.success" },
        { count },
      ),
    });
    setNotificationVisible(true);
  };

  const handleSaveReferral = (sampleIndex, formValues) => {
    setSamples(
      samples.map((s, idx) =>
        idx === sampleIndex ? stageReferral(s, formValues) : s,
      ),
    );
    notifyStaged(1);
    closeForm();
  };

  const isInHouse = (sample) =>
    Boolean(sample.sampleItemId) && !sample.referralItems?.[0];

  const handleBulkReferral = (formValues) => {
    const count = samples.filter(isInHouse).length;
    setSamples(
      samples.map((s) => (isInHouse(s) ? stageReferral(s, formValues) : s)),
    );
    notifyStaged(count);
    setBulkOpen(false);
  };

  const dispatchReferral = (referral) =>
    new Promise((resolve) =>
      postToOpenElisServerJsonResponse(
        `/rest/referrals/${encodeURIComponent(referral.referralId)}/dispatch-subcontract`,
        JSON.stringify({
          handoffDatetime: referral.handoffDatetime || "",
          notes: referral.subcontractNotes || "",
        }),
        resolve,
      ),
    );

  /**
   * A tube referred with several tests holds one referral per test, and the
   * tube is dispatched as a whole: each of its draft referrals is sent, one
   * after the other, so none is left a draft the row no longer offers to
   * dispatch (OGC-1750). The order is reloaded once any was sent, so the row
   * shows what was stored even when one was refused.
   */
  const handleDispatch = async (sample) => {
    const drafts = savedDrafts(sample);
    if (!drafts.length) {
      addNotification({
        kind: NotificationKinds.error,
        title: intl.formatMessage({ id: "notification.title" }),
        message: intl.formatMessage({
          id: "label.referOut.dispatch.notSaved",
          defaultMessage: "Save the referral before dispatching.",
        }),
      });
      setNotificationVisible(true);
      return;
    }
    setSavingSampleId(sample.sampleItemId);
    let failure = null;
    let sent = 0;
    for (const referral of drafts) {
      const response = await dispatchReferral(referral);
      if (response && !response.error) {
        sent += 1;
      } else {
        failure = failure || response || {};
      }
    }
    setSavingSampleId(null);
    const refusal =
      failure &&
      (failure.error ||
        intl.formatMessage({
          id: "label.referOut.dispatch.error",
          defaultMessage: "Failed to dispatch referral.",
        }));
    addNotification({
      kind: failure ? NotificationKinds.error : NotificationKinds.success,
      title: intl.formatMessage({ id: "notification.title" }),
      message: !failure
        ? intl.formatMessage({
            id: "label.referOut.dispatch.success",
            defaultMessage: "Referral dispatched.",
          })
        : sent
          ? intl.formatMessage(
              {
                id: "label.referOut.dispatch.partial",
                defaultMessage:
                  "Dispatched {sent} of {total} referrals of this sample. Not dispatched: {error}",
              },
              { sent, total: drafts.length, error: refusal },
            )
          : refusal,
    });
    setNotificationVisible(true);
    if (sent && labNumber) {
      loadOrder(labNumber, false);
    }
  };

  const rows = samples
    .map((sample, index) => ({ sample, index }))
    .filter(({ sample }) => sample.sampleItemId)
    .map(({ sample, index }) => ({
      id: String(sample.sampleItemId),
      sampleIndex: index,
      sampleId: `${labNumber || ""}-${index + 1}`,
      sampleType: sample.sampleTypeName || sample.name || "---",
      tests: sample.tests || [],
      referral: shownReferral(sample),
    }));

  const headers = [
    {
      key: "sampleId",
      header: intl.formatMessage({
        id: "label.referOut.column.sampleId",
        defaultMessage: "Sample ID",
      }),
    },
    {
      key: "sampleType",
      header: intl.formatMessage({
        id: "label.referOut.column.sampleType",
        defaultMessage: "Sample Type",
      }),
    },
    {
      key: "tests",
      header: intl.formatMessage({
        id: "label.referOut.column.tests",
        defaultMessage: "Tests",
      }),
    },
    {
      key: "referringLab",
      header: intl.formatMessage({
        id: "label.referOut.column.referringLab",
        defaultMessage: "Reference lab",
      }),
    },
    {
      key: "status",
      header: intl.formatMessage({
        id: "label.referOut.column.status",
        defaultMessage: "Subcontract Status",
      }),
    },
    {
      key: "actions",
      header: intl.formatMessage({
        id: "label.referOut.column.actions",
        defaultMessage: "Actions",
      }),
    },
  ];

  const renderTests = (tests) => {
    if (!tests || tests.length === 0) {
      return <span className="cds--type-helper-text-01">—</span>;
    }
    return (
      <div className="refer-out-test-chips">
        {tests.map((t) => (
          <Tag key={t.id} type="cool-gray" size="sm">
            {t.name}
          </Tag>
        ))}
      </div>
    );
  };

  const renderReferringLab = (referral) => {
    if (!referral || !referral.referredInstituteId) return "—";
    if (referral.referredInstituteName) return referral.referredInstituteName;
    const match = referralOrganizations.find(
      (o) => o.id === referral.referredInstituteId,
    );
    return match ? match.value : referral.referredInstituteId;
  };

  if (rows.length === 0) {
    return (
      <Tile className="order-section refer-out-section">
        <h4>
          <FormattedMessage
            id="label.referOut.section.title"
            defaultMessage="Refer Out / Subcontract"
          />
        </h4>
        <InlineNotification
          kind="info"
          lowContrast
          hideCloseButton
          title={intl.formatMessage({
            id: "label.referOut.empty.title",
            defaultMessage: "No samples available for referral",
          })}
          subtitle={intl.formatMessage({
            id: "label.referOut.empty.subtitle",
            defaultMessage:
              "Samples appear here once they are saved. Save the order first to refer specimens out.",
          })}
        />
      </Tile>
    );
  }

  return (
    <Tile className="order-section refer-out-section">
      <h4>
        <FormattedMessage
          id="label.referOut.section.title"
          defaultMessage="Refer Out / Subcontract"
        />
      </h4>
      <p className="section-description">
        <FormattedMessage
          id="label.referOut.section.description"
          defaultMessage="Refer specimens to an external lab. Each sample carries its full chain-of-custody metadata."
        />
      </p>

      <div className="refer-out-bulk">
        <Button
          kind="tertiary"
          size="sm"
          data-testid="refer-out-all"
          disabled={!samples.some(isInHouse) || bulkOpen}
          onClick={() => {
            setExpandedSampleId(null);
            setBulkOpen(true);
          }}
        >
          <FormattedMessage
            id="label.referOut.action.referOutAll"
            defaultMessage="Refer out all in-house samples"
          />
        </Button>
        {bulkOpen && (
          <div
            className="refer-out-bulk__form"
            data-testid="refer-out-bulk-form"
          >
            <OrderReferOutForm
              referralOrganizations={referralOrganizations}
              referralReasons={referralReasons}
              onSave={handleBulkReferral}
              onCancel={() => setBulkOpen(false)}
            />
          </div>
        )}
      </div>

      <DataTable rows={rows} headers={headers}>
        {({ rows: dtRows, headers: dtHeaders, getTableProps, getRowProps }) => (
          <Table {...getTableProps()} size="md">
            <TableHead>
              <TableRow>
                <TableExpandHeader />
                {dtHeaders.map((header) => (
                  <TableHeader key={header.key}>{header.header}</TableHeader>
                ))}
              </TableRow>
            </TableHead>
            <TableBody>
              {dtRows.map((row) => {
                const data = rows.find((r) => r.id === row.id);
                if (!data) {
                  return null;
                }
                const referral = data.referral;
                const isExpanded = expandedSampleId === row.id;
                const isSaving = savingSampleId === row.id;
                return (
                  <React.Fragment key={row.id}>
                    <TableExpandRow
                      {...getRowProps({ row })}
                      isExpanded={isExpanded}
                      onExpand={() =>
                        setExpandedSampleId(isExpanded ? null : row.id)
                      }
                    >
                      <TableCell>{data.sampleId}</TableCell>
                      <TableCell>{data.sampleType}</TableCell>
                      <TableCell>{renderTests(data.tests)}</TableCell>
                      <TableCell>{renderReferringLab(referral)}</TableCell>
                      <TableCell>
                        {referral?.pendingSave ? (
                          <Tag
                            type="blue"
                            size="sm"
                            data-testid="refer-out-pending"
                          >
                            <FormattedMessage
                              id="label.referOut.status.pendingSave"
                              defaultMessage="Pending save"
                            />
                          </Tag>
                        ) : (
                          <ReferralStatusTag
                            status={referral?.referralStatus}
                          />
                        )}
                      </TableCell>
                      <TableCell>
                        {!referral && (
                          <Button
                            kind="tertiary"
                            size="sm"
                            onClick={() => setExpandedSampleId(row.id)}
                          >
                            <FormattedMessage
                              id="label.referOut.action.referOut"
                              defaultMessage="Refer Out"
                            />
                          </Button>
                        )}
                        {referral && (
                          <OverflowMenu
                            size="sm"
                            flipped
                            aria-label={intl.formatMessage({
                              id: "label.referOut.column.actions",
                            })}
                          >
                            <OverflowMenuItem
                              itemText={intl.formatMessage({
                                id: "label.referOut.action.edit",
                                defaultMessage: "Edit",
                              })}
                              onClick={() => setExpandedSampleId(row.id)}
                            />
                            {referral.referralStatus === "DRAFT" && (
                              <OverflowMenuItem
                                itemText={intl.formatMessage({
                                  id: "label.referOut.action.dispatch",
                                  defaultMessage: "Dispatch",
                                })}
                                disabled={isSaving}
                                onClick={() =>
                                  handleDispatch(samples[data.sampleIndex])
                                }
                              />
                            )}
                          </OverflowMenu>
                        )}
                      </TableCell>
                    </TableExpandRow>
                    {isExpanded && (
                      <TableExpandedRow colSpan={dtHeaders.length + 1}>
                        <OrderReferOutForm
                          initialValues={referral || {}}
                          referralOrganizations={referralOrganizations}
                          referralReasons={referralReasons}
                          isSaving={isSaving}
                          onSave={(values) =>
                            handleSaveReferral(data.sampleIndex, values)
                          }
                          onCancel={closeForm}
                        />
                      </TableExpandedRow>
                    )}
                  </React.Fragment>
                );
              })}
            </TableBody>
          </Table>
        )}
      </DataTable>
    </Tile>
  );
};

export default OrderReferOutSection;
