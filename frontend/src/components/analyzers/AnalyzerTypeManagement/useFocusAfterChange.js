import { useEffect, useRef } from "react";

// A keyboard user loses their place when the button they pressed disappears
// (Remove) or when the new row appears elsewhere (Add). The caller names the
// element that should take focus once the change has been rendered.
const useFocusAfterChange = (changed) => {
  const target = useRef(null);
  useEffect(() => {
    if (target.current === null) return;
    const id = target.current;
    target.current = null;
    document.getElementById(id)?.focus();
  }, [changed]);
  return (id) => {
    target.current = id;
  };
};

export default useFocusAfterChange;
