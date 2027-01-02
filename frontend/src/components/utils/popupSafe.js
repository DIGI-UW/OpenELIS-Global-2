// Some blockers return a closed or stub window instead of null.
// Never pass "noopener": window.open then returns null even on success.
export const openPopupSafe = (url) => {
  let popup;
  try {
    popup = window.open(url, "_blank");
  } catch {
    popup = null;
  }
  return Boolean(popup) && popup.closed === false;
};
