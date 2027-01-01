import React, { useState } from "react";
import { Button } from "@carbon/react";
import { Warning } from "@carbon/icons-react";
import { FormattedMessage } from "react-intl";
import InlineNceForm from "../nonconform/common/InlineNceForm";

/**
 * Report NCE for the order on screen, and the form it opens. An order step
 * passes it to OrderWorkflowLayout as pageActions, so it sits after the
 * step's content and above the To continue checklist and the footer, never
 * among the Save and Back buttons.
 */
const OrderNceAction = ({ labNumber }) => {
  const [open, setOpen] = useState(false);
  if (!labNumber) {
    return null;
  }
  return (
    <>
      <Button
        kind="danger--tertiary"
        size="md"
        renderIcon={Warning}
        onClick={() => setOpen((v) => !v)}
      >
        <FormattedMessage
          id="nce.button.reportNce"
          defaultMessage="Report NCE"
        />
      </Button>
      {open && (
        <InlineNceForm
          accessionNumber={labNumber}
          onClose={() => setOpen(false)}
          onSubmitSuccess={() => setOpen(false)}
        />
      )}
    </>
  );
};

export default OrderNceAction;
