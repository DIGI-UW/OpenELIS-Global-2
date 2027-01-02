import React, { useEffect, useState } from "react";
import {
  Button,
  ComposedModal,
  InlineNotification,
  ModalBody,
  ModalFooter,
  ModalHeader,
} from "@carbon/react";
import { useIntl } from "react-intl";

import {
  activateAnalyzer,
  changeAnalyzerUse,
  deactivateAnalyzer,
  getInstrumentOpenRuns,
  reactivateAnalyzer,
  type AnalyzerActivationResultView,
  type AnalyzerDeactivationResultView,
  type AnalyzerUseChangeView,
} from "../../../services/analyzerService";
import { analyzerErrorText } from "../analyzerErrors";
import type { Analyzer } from "../types";

export type AnalyzerLifecycleAction =
  | "activate"
  | "deactivate"
  | "reactivate"
  | "retire"
  | "restore"
  | "delete";

interface AnalyzerLifecycleModalProps {
  action: AnalyzerLifecycleAction;
  analyzer: Analyzer;
  open: boolean;
  onClose: () => void;
  onConfirm: (analyzerId: string) => void;
}

interface LifecycleBlocker {
  code: string;
  args?: Record<string, unknown>;
}

const AnalyzerLifecycleModal = ({
  action,
  analyzer,
  open,
  onClose,
  onConfirm,
}: AnalyzerLifecycleModalProps) => {
  const intl = useIntl();
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [blockers, setBlockers] = useState<LifecycleBlocker[]>([]);
  const [openRuns, setOpenRuns] = useState(0);
  const isDeactivation = action === "deactivate";
  const isDanger = isDeactivation || action === "retire" || action === "delete";

  useEffect(() => {
    if (!open || action !== "retire" || !analyzer.id) {
      return undefined;
    }
    const controller = new AbortController();
    getInstrumentOpenRuns(analyzer.id, setOpenRuns, controller.signal);
    return () => controller.abort();
  }, [open, action, analyzer.id]);

  const message = (suffix: string) =>
    intl.formatMessage({ id: `analyzer.lifecycle.${action}.${suffix}` });

  const formatBlocker = (blocker: LifecycleBlocker) => {
    const id = blocker.code;
    const known = Boolean(
      id && Object.prototype.hasOwnProperty.call(intl.messages, id),
    );
    return intl.formatMessage(
      {
        id: known ? id : "analyzer.setup.connect.activation.blockerUnknown",
      },
      blocker.args,
    );
  };

  const finish = (analyzerId: string) => {
    setSubmitting(false);
    onConfirm(analyzerId);
    onClose();
  };

  const handleDeactivation = (
    response: AnalyzerDeactivationResultView | undefined,
  ) => {
    if (response?.deactivated) {
      finish(response.analyzerId);
      return;
    }
    setSubmitting(false);
    setError(
      analyzerErrorText(intl, response, `analyzer.lifecycle.${action}.error`),
    );
  };

  const handleActivation = (
    response: AnalyzerActivationResultView | undefined,
  ) => {
    if (response?.activated) {
      finish(response.analyzerId);
      return;
    }
    setSubmitting(false);
    if (response?.blockers?.length) {
      setBlockers(response.blockers);
      return;
    }
    setError(
      analyzerErrorText(intl, response, `analyzer.lifecycle.${action}.error`),
    );
  };

  const handleUseChange =
    (analyzerId: string) => (response: AnalyzerUseChangeView | undefined) => {
      if (response?.changed) {
        finish(analyzerId);
        return;
      }
      setSubmitting(false);
      setError(
        analyzerErrorText(intl, response, `analyzer.lifecycle.${action}.error`),
      );
    };

  const handleConfirm = () => {
    if (!analyzer.id) {
      setError(message("error"));
      return;
    }

    setSubmitting(true);
    setError(null);
    setBlockers([]);
    if (action === "retire" || action === "restore" || action === "delete") {
      changeAnalyzerUse(analyzer.id, action, handleUseChange(analyzer.id));
    } else if (isDeactivation) {
      deactivateAnalyzer(analyzer.id, handleDeactivation);
    } else if (action === "activate") {
      activateAnalyzer(analyzer.id, handleActivation);
    } else {
      reactivateAnalyzer(analyzer.id, handleActivation);
    }
  };

  const handleClose = () => {
    if (!submitting) {
      onClose();
    }
  };

  return (
    <ComposedModal
      open={open}
      onClose={handleClose}
      preventCloseOnClickOutside
      danger={isDanger}
      data-testid="analyzer-lifecycle-modal"
    >
      <ModalHeader title={message("title")} />
      <ModalBody>
        {error && (
          <InlineNotification
            kind="error"
            title={message("errorTitle")}
            subtitle={error}
            lowContrast
            hideCloseButton
          />
        )}
        {blockers.length > 0 && (
          <>
            <InlineNotification
              kind="error"
              title={message("blockedTitle")}
              subtitle={message("blockedMessage")}
              lowContrast
              hideCloseButton
            />
            <ul>
              {blockers.map((blocker, index) => (
                <li key={`${blocker.code}-${index}`}>
                  {formatBlocker(blocker)}
                </li>
              ))}
            </ul>
          </>
        )}
        <p>
          {intl.formatMessage(
            { id: `analyzer.lifecycle.${action}.message` },
            { name: analyzer.name },
          )}
        </p>
        {action === "retire" && openRuns > 0 && (
          <p data-testid="analyzer-lifecycle-open-runs">
            {intl.formatMessage(
              { id: "analyzer.lifecycle.retire.openRuns" },
              { count: openRuns },
            )}
          </p>
        )}
      </ModalBody>
      <ModalFooter>
        <Button kind="secondary" onClick={handleClose} disabled={submitting}>
          {message("cancel")}
        </Button>
        <Button
          kind={isDanger ? "danger" : "primary"}
          onClick={handleConfirm}
          disabled={submitting}
        >
          {message("confirm")}
        </Button>
      </ModalFooter>
    </ComposedModal>
  );
};

export default AnalyzerLifecycleModal;
