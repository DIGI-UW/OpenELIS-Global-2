import React, {
  forwardRef,
  useEffect,
  useImperativeHandle,
  useMemo,
  useRef,
  useState,
} from "react";
import { Layer, TextArea } from "@carbon/react";
import { useIntl } from "react-intl";
import { getTextMacros } from "./TextMacroService";
import {
  expandMacroToken,
  filterMacroSuggestions,
  getMacroToken,
} from "./macroTextEngine";
import "./textMacro.scss";

const groupByCategory = (items) => {
  const groups = [];
  items.forEach((macro) => {
    const group = groups.find((entry) => entry.category === macro.category);
    if (group) {
      group.items.push(macro);
    } else {
      groups.push({ category: macro.category, items: [macro] });
    }
  });
  return groups;
};

const sameCode = (macro, code) =>
  macro.code.toLowerCase() === code.toLowerCase();

/**
 * The caret after a held code is expanded or its Space typed. A caret the user
 * typed on past the code keeps its place in the text after it, a caret moved
 * before the code stays put, and any other caret goes to the end of the edit.
 */
const caretAfterHeldEdit = (typedOn, heldToken, editCaret, delta) => {
  if (typedOn == null) return editCaret;
  if (typedOn > heldToken.end) return typedOn + delta;
  if (typedOn < heldToken.start) return typedOn;
  return editCaret;
};

const MacroTextArea = forwardRef(
  (
    { context, value = "", onChange, onKeyDown, helperText, ...textAreaProps },
    ref,
  ) => {
    const intl = useIntl();
    const inputRef = useRef(null);
    const [macros, setMacros] = useState([]);
    const [loaded, setLoaded] = useState(false);
    const [loading, setLoading] = useState(false);
    const [open, setOpen] = useState(false);
    const [token, setToken] = useState(null);
    const [activeIndex, setActiveIndex] = useState(0);
    const [sharedCode, setSharedCode] = useState(null);
    const [announcement, setAnnouncement] = useState("");
    const requestRef = useRef(null);
    const heldKeyRef = useRef(null);

    useImperativeHandle(ref, () => inputRef.current);

    useEffect(() => {
      requestRef.current?.abort();
      heldKeyRef.current = null;
      setMacros([]);
      setLoaded(false);
      setLoading(false);
      setOpen(false);
      return () => requestRef.current?.abort();
    }, [context]);

    const load = () => {
      if (loaded || loading) return;
      requestRef.current?.abort();
      const controller = new AbortController();
      requestRef.current = controller;
      setLoading(true);
      getTextMacros(context, controller.signal)
        .then((items) => {
          setMacros(Array.isArray(items) ? items : items?.items || []);
          setLoaded(true);
        })
        .catch((error) => {
          if (error.name === "AbortError") return;
          setAnnouncement(
            intl.formatMessage({ id: "textMacro.runtime.loadError" }),
          );
        })
        .finally(() => {
          if (!controller.signal.aborted) setLoading(false);
        });
    };

    const groups = useMemo(() => {
      const matches = sharedCode
        ? macros.filter((macro) => sameCode(macro, sharedCode))
        : filterMacroSuggestions(macros, token?.token);
      return groupByCategory(matches);
    }, [macros, token, sharedCode]);

    const suggestions = useMemo(
      () => groups.flatMap((group) => group.items),
      [groups],
    );

    useEffect(() => {
      if (!open || sharedCode) return;
      setAnnouncement(
        intl.formatMessage(
          { id: "textMacro.runtime.resultCount" },
          { count: suggestions.length },
        ),
      );
    }, [intl, open, sharedCode, suggestions.length]);

    const listVisible = open && (loading || suggestions.length > 0);

    useEffect(() => {
      if (!listVisible) return undefined;
      const closeList = (event) => {
        if (event.key !== "Escape" || event.target !== inputRef.current) return;
        event.stopPropagation();
        event.preventDefault();
        setOpen(false);
        setSharedCode(null);
      };
      // Carbon Modal closes on Escape from a document capture listener; only a window capture listener runs first.
      window.addEventListener("keydown", closeList, true);
      return () => window.removeEventListener("keydown", closeList, true);
    }, [listVisible]);

    const emitValue = (nextValue) => {
      onChange({ target: { value: nextValue } });
    };

    const replaceToken = (
      macro,
      suffix = "",
      replacementToken = token,
      caretFor = (expansion) => expansion.caret,
    ) => {
      if (!replacementToken) return false;
      const expansion = expandMacroToken(
        value,
        replacementToken,
        macro,
        suffix,
      );
      if (!expansion) return false;
      if (
        textAreaProps.maxLength &&
        expansion.value.length > textAreaProps.maxLength
      ) {
        setOpen(false);
        setAnnouncement(
          intl.formatMessage(
            { id: "textMacro.runtime.tooLong" },
            { code: macro.code },
          ),
        );
        return false;
      }
      const caret = caretFor(expansion);
      emitValue(expansion.value);
      setOpen(false);
      setSharedCode(null);
      setAnnouncement(
        intl.formatMessage(
          { id: "textMacro.runtime.inserted" },
          { code: macro.code },
        ),
      );
      requestAnimationFrame(() => {
        inputRef.current?.focus();
        inputRef.current?.setSelectionRange(caret, caret);
      });
      return true;
    };

    const updateToken = (event) => {
      const nextToken = getMacroToken(
        event.target.value,
        event.target.selectionStart ?? event.target.value.length,
      );
      setToken(nextToken);
      setActiveIndex(0);
      setSharedCode(null);
      setOpen(Boolean(nextToken?.token?.startsWith(".")));
      onChange(event);
    };

    const expandExactCode = (currentToken, key, caretFor) => {
      const exact = currentToken
        ? macros.filter((macro) => sameCode(macro, currentToken.token))
        : [];
      if (exact.length > 1 && !sharedCode) {
        setSharedCode(currentToken.token);
        setActiveIndex(0);
        setOpen(true);
        setAnnouncement(
          intl.formatMessage(
            { id: "textMacro.runtime.sharedCode" },
            { count: exact.length, code: exact[0].code },
          ),
        );
        return true;
      }
      return (
        exact.length === 1 &&
        replaceToken(exact[0], key === " " ? " " : "", currentToken, caretFor)
      );
    };

    useEffect(() => {
      const held = heldKeyRef.current;
      if (loading || !held) return;
      heldKeyRef.current = null;
      const { token: heldToken, key } = held;
      if (value.slice(heldToken.start, heldToken.end) !== heldToken.token) {
        return;
      }
      const typedOn = inputRef.current?.selectionStart;
      const keepCaret = (editCaret, nextValue) =>
        caretAfterHeldEdit(
          typedOn,
          heldToken,
          editCaret,
          nextValue.length - value.length,
        );
      if (
        expandExactCode(heldToken, key, (expansion) =>
          keepCaret(expansion.caret, expansion.value),
        ) ||
        key !== " "
      ) {
        return;
      }
      const nextValue = `${value.slice(0, heldToken.end)} ${value.slice(heldToken.end)}`;
      const caret = keepCaret(heldToken.end + 1, nextValue);
      emitValue(nextValue);
      requestAnimationFrame(() => {
        inputRef.current?.setSelectionRange(caret, caret);
      });
    });

    const handleKeyDown = (event) => {
      const currentToken = getMacroToken(
        value,
        event.currentTarget.selectionStart ?? value.length,
      );
      setToken(currentToken);
      const expandKey = event.key === " " || event.key === "Tab";

      if (expandKey && loading && heldKeyRef.current) {
        heldKeyRef.current = null;
      } else if (expandKey && loading && currentToken?.token.length > 1) {
        event.preventDefault();
        heldKeyRef.current = { token: currentToken, key: event.key };
        return;
      }
      if (expandKey && expandExactCode(currentToken, event.key)) {
        event.preventDefault();
        return;
      }
      if (open && suggestions.length > 0 && event.key === "ArrowDown") {
        event.preventDefault();
        setActiveIndex((current) => (current + 1) % suggestions.length);
        return;
      }
      if (open && suggestions.length > 0 && event.key === "ArrowUp") {
        event.preventDefault();
        setActiveIndex(
          (current) => (current - 1 + suggestions.length) % suggestions.length,
        );
        return;
      }
      if (
        open &&
        suggestions.length > 0 &&
        (event.key === "Enter" || event.key === "Tab")
      ) {
        event.preventDefault();
        replaceToken(suggestions[activeIndex]);
        return;
      }
      if (event.key === "Escape") {
        setOpen(false);
        setSharedCode(null);
      }
      onKeyDown?.(event);
    };

    const listboxId = `${textAreaProps.id}-macro-options`;

    return (
      <div className="text-macro-field">
        <TextArea
          {...textAreaProps}
          helperText={
            helperText ?? intl.formatMessage({ id: "textMacro.runtime.helper" })
          }
          ref={inputRef}
          value={value}
          onFocus={(event) => {
            load();
            textAreaProps.onFocus?.(event);
          }}
          onChange={updateToken}
          onKeyDown={handleKeyDown}
          aria-autocomplete="list"
          aria-controls={open ? listboxId : undefined}
          aria-activedescendant={
            open && suggestions[activeIndex]
              ? `${listboxId}-${suggestions[activeIndex].id}`
              : undefined
          }
        />
        {listVisible && (
          <Layer className="text-macro-field__popover">
            <div
              id={listboxId}
              role="listbox"
              aria-label={intl.formatMessage({
                id: "textMacro.runtime.suggestions",
              })}
              className="text-macro-field__options"
            >
              {loading ? (
                <div className="text-macro-field__status">
                  {intl.formatMessage({ id: "textMacro.runtime.loading" })}
                </div>
              ) : (
                groups.map((group) => {
                  const label = intl.formatMessage({
                    id: `textMacro.category.${group.category}`,
                  });
                  return (
                    <div
                      role="group"
                      aria-label={label}
                      key={group.category}
                      className="text-macro-field__group"
                    >
                      <div
                        className="text-macro-field__heading"
                        role="presentation"
                      >
                        <span className="text-macro-field__category">
                          {label}
                        </span>
                        <span className="text-macro-field__category-helper">
                          {intl.formatMessage({
                            id: `textMacro.category.${group.category}.helper`,
                          })}
                        </span>
                      </div>
                      {group.items.map((macro) => {
                        const index = suggestions.indexOf(macro);
                        return (
                          <button
                            id={`${listboxId}-${macro.id}`}
                            type="button"
                            role="option"
                            aria-selected={index === activeIndex}
                            className="text-macro-field__option"
                            key={macro.id}
                            onMouseDown={(event) => event.preventDefault()}
                            onClick={() => replaceToken(macro)}
                          >
                            <span className="text-macro-field__code">
                              {macro.code}
                            </span>
                            <span>{macro.expansionText}</span>
                          </button>
                        );
                      })}
                    </div>
                  );
                })
              )}
            </div>
          </Layer>
        )}
        <span className="text-macro-field__announcement" aria-live="polite">
          {announcement}
        </span>
      </div>
    );
  },
);

MacroTextArea.displayName = "MacroTextArea";

export default MacroTextArea;
