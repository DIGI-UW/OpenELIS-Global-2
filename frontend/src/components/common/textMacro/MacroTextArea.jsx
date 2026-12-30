import React, {
  forwardRef,
  useEffect,
  useImperativeHandle,
  useLayoutEffect,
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

/** Codes whose field unmounted while they waited for the phrases, by field id. */
const unmountedWaits = new Map();

/**
 * The text once a waiting code is settled without its field: the phrase when
 * exactly one uses the code and it fits, otherwise the code and the Space typed
 * after it. Null when the code is no longer where it was typed.
 */
const settledText = (value, token, phrases, maxLength) => {
  if (value.slice(token.start, token.end) !== token.token) return null;
  const exact = (phrases || []).filter((macro) => sameCode(macro, token.token));
  const expansion =
    exact.length === 1 ? expandMacroToken(value, token, exact[0], " ") : null;
  if (expansion && !(maxLength && expansion.value.length > maxLength)) {
    return expansion.value;
  }
  return `${value.slice(0, token.end)} ${value.slice(token.end)}`;
};

/**
 * Settles a code whose field went away. The text and handler used are the
 * newest the form gave: a field showing the wait now, else the last one that
 * showed it, else the field the code was typed in.
 */
const settleWait = (wait, phrases) => {
  if (unmountedWaits.get(wait.id) === wait) unmountedWaits.delete(wait.id);
  wait.settled = true;
  const followers = [...wait.followers];
  const writer =
    [...followers].reverse().find((follower) => !follower.gone()) ||
    followers[followers.length - 1];
  const source = writer ? writer.latest() : wait;
  const text = settledText(source.value, wait.token, phrases, source.maxLength);
  if (text != null) source.onChange({ target: { value: text } });
  followers.forEach((follower) => follower.release());
  wait.onPendingChange?.(false);
};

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

/**
 * A text area that expands phrase codes. A code typed with Space before the
 * phrases have loaded waits for them; onPendingChange(true) and then (false)
 * tell the form while it waits, and a form that passes it holds every action
 * that reads the text until then. Without onPendingChange, leaving the field
 * types the waiting Space, so a form that reads the text at once gets what
 * was typed. Escape, or a change of the field's context, drops the wait and
 * types the Space. A Tab is never held: it moves on as it does without a
 * phrase for the code.
 *
 * A field that unmounts while a code waits (a collapsed row) lets the phrase
 * request finish, so the form still gets the phrase; a code several phrases
 * share, which needs a choice, gets its Space. A field mounted again with the
 * same id and the same text follows that wait: it stays read-only and pending
 * until the phrase arrives. The code is settled through the newest text and
 * onChange the form gave, so what the form changed meanwhile is kept, and a
 * text put in the field meanwhile is left as it is.
 */
const MacroTextArea = forwardRef(
  (
    {
      context,
      value = "",
      onChange,
      onKeyDown,
      onPendingChange,
      helperText,
      ...textAreaProps
    },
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
    const [pending, setPending] = useState(false);
    const pendingChangeRef = useRef(onPendingChange);
    pendingChangeRef.current = onPendingChange;
    const settleHeldRef = useRef(null);
    const phrasesRef = useRef(null);
    const unmountedRef = useRef(false);
    const latestRef = useRef(null);
    latestRef.current = {
      value,
      onChange,
      id: textAreaProps.id,
      maxLength: textAreaProps.maxLength,
    };
    const [waitingFor, setWaitingFor] = useState(() => {
      const wait = textAreaProps.id && unmountedWaits.get(textAreaProps.id);
      return wait && wait.value === value ? wait : null;
    });

    useImperativeHandle(ref, () => inputRef.current);

    const hold = (held) => {
      heldKeyRef.current = held;
      setPending(Boolean(held));
    };

    useLayoutEffect(
      () => () => {
        unmountedRef.current = true;
      },
      [],
    );

    const waiting = pending || Boolean(waitingFor);
    useEffect(() => {
      if (!waiting) return undefined;
      pendingChangeRef.current?.(true);
      return () => {
        if (!unmountedRef.current) pendingChangeRef.current?.(false);
      };
    }, [waiting]);

    useEffect(() => {
      requestRef.current?.abort();
      settleHeldRef.current?.(false);
      setMacros([]);
      setLoaded(false);
      setLoading(false);
      setOpen(false);
      return () => {
        if (!(unmountedRef.current && heldKeyRef.current)) {
          requestRef.current?.abort();
        }
      };
    }, [context]);

    useEffect(
      () => () => {
        const held = heldKeyRef.current;
        if (!held || !phrasesRef.current) return;
        const latest = latestRef.current;
        const wait = {
          id: latest.id,
          token: held.token,
          value: latest.value,
          maxLength: latest.maxLength,
          onChange: latest.onChange,
          onPendingChange: pendingChangeRef.current,
          followers: new Set(),
        };
        if (wait.id) unmountedWaits.set(wait.id, wait);
        phrasesRef.current.then((phrases) => settleWait(wait, phrases));
      },
      [],
    );

    useEffect(() => {
      if (!waitingFor) return undefined;
      if (waitingFor.settled) {
        setWaitingFor(null);
        return undefined;
      }
      const follower = {
        latest: () => latestRef.current,
        gone: () => unmountedRef.current,
        release: () => {
          if (unmountedRef.current) pendingChangeRef.current?.(false);
          else setWaitingFor(null);
        },
      };
      waitingFor.followers.add(follower);
      return () => {
        if (!unmountedRef.current) waitingFor.followers.delete(follower);
      };
    }, [waitingFor]);

    const load = () => {
      if (loaded || loading) return;
      requestRef.current?.abort();
      const controller = new AbortController();
      requestRef.current = controller;
      setLoading(true);
      const phrases = getTextMacros(context, controller.signal).then(
        (items) => (Array.isArray(items) ? items : items?.items || []),
        (error) => {
          if (error.name !== "AbortError" && !unmountedRef.current) {
            setAnnouncement(
              intl.formatMessage({ id: "textMacro.runtime.loadError" }),
            );
          }
          return null;
        },
      );
      phrasesRef.current = phrases;
      phrases.then((items) => {
        if (unmountedRef.current || controller.signal.aborted) return;
        if (items) {
          setMacros(items);
          setLoaded(true);
        }
        setLoading(false);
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
        settleHeldRef.current?.(false);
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
      {
        suffix = "",
        replacementToken = token,
        caretFor = (expansion) => expansion.caret,
        refocus = true,
      } = {},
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
      if (refocus) {
        requestAnimationFrame(() => {
          inputRef.current?.focus();
          inputRef.current?.setSelectionRange(caret, caret);
        });
      }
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

    const expandExactCode = (currentToken, key, options = {}) => {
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
        replaceToken(exact[0], {
          ...options,
          suffix: key === " " ? " " : "",
          replacementToken: currentToken,
        })
      );
    };

    /**
     * Ends the wait of a code held with Space: expands the code when asked
     * and a phrase uses it, otherwise types the Space. The caret and the focus
     * are left where the user put them.
     */
    const settleHeld = (expand) => {
      const held = heldKeyRef.current;
      if (!held) return;
      hold(null);
      const heldToken = held.token;
      if (value.slice(heldToken.start, heldToken.end) !== heldToken.token) {
        return;
      }
      const focused = document.activeElement === inputRef.current;
      const typedOn = inputRef.current?.selectionStart;
      const keepCaret = (editCaret, nextValue) =>
        caretAfterHeldEdit(
          typedOn,
          heldToken,
          editCaret,
          nextValue.length - value.length,
        );
      if (
        expand &&
        expandExactCode(heldToken, " ", {
          caretFor: (expansion) => keepCaret(expansion.caret, expansion.value),
          refocus: focused,
        })
      ) {
        return;
      }
      const nextValue = `${value.slice(0, heldToken.end)} ${value.slice(heldToken.end)}`;
      const caret = keepCaret(heldToken.end + 1, nextValue);
      emitValue(nextValue);
      if (focused) {
        requestAnimationFrame(() => {
          inputRef.current?.setSelectionRange(caret, caret);
        });
      }
    };
    settleHeldRef.current = settleHeld;

    useEffect(() => {
      if (!loading) settleHeld(true);
    });

    const handleKeyDown = (event) => {
      if (waitingFor) {
        onKeyDown?.(event);
        return;
      }
      const currentToken = getMacroToken(
        value,
        event.currentTarget.selectionStart ?? value.length,
      );
      setToken(currentToken);
      const expandKey = event.key === " " || event.key === "Tab";

      if (event.key === " " && loading && heldKeyRef.current) {
        hold(null);
      } else if (
        event.key === " " &&
        loading &&
        currentToken?.token.length > 1
      ) {
        event.preventDefault();
        hold({ token: currentToken });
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
        settleHeld(false);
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
          readOnly={Boolean(waitingFor) || textAreaProps.readOnly}
          onFocus={(event) => {
            load();
            textAreaProps.onFocus?.(event);
          }}
          onBlur={(event) => {
            if (!pendingChangeRef.current) settleHeld(false);
            textAreaProps.onBlur?.(event);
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
