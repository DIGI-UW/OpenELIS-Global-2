import { useEffect, useState } from "react";

// Carbon's Modal focuses its primary button on open, a no-op while it is disabled.
export const MODAL_FIRST_FIELD = "select, input:not([type=hidden]), textarea";

export const CASE_CURRENT_STEP = "microbiology-case-current-step";

// Browsers drop focus to <body> when the focused control unmounts or turns disabled.
export const returnFocus = (trigger) =>
  setTimeout(() => {
    if (document.activeElement !== document.body) return;
    if (trigger?.isConnected && trigger !== document.body) trigger.focus();
    else
      document
        .getElementById(CASE_CURRENT_STEP)
        ?.focus({ preventScroll: true });
  });

export const useReturnFocus = () => {
  const [trigger] = useState(() => document.activeElement);
  useEffect(() => () => returnFocus(trigger), [trigger]);
};

export const ReturnFocus = () => {
  useReturnFocus();
  return null;
};
