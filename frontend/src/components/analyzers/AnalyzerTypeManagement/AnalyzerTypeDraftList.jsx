import React, { useCallback, useEffect, useState } from "react";
import {
  ActionableNotification,
  IconButton,
  Loading,
  Modal,
  Search,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableHeader,
  TableRow,
  Tag,
} from "@carbon/react";
import { Edit, TrashCan } from "@carbon/icons-react";
import { FormattedMessage, useIntl } from "react-intl";
import {
  deleteAnalyzerTypeDraft,
  listAnalyzerTypeDrafts,
} from "../../../services/analyzerService";
import "./AnalyzerTypeManagement.scss";

const SEARCH_DELAY_MS = 300;

/**
 * The drafts still being worked on: those never published, each of which holds
 * its name until it is finished or discarded. The server filters and sorts them
 * and returns every draft unpaged, like the types list.
 */
const AnalyzerTypeDraftList = ({ bridgeId, onEdit, onError }) => {
  const intl = useIntl();
  const [searchText, setSearchText] = useState("");
  const [search, setSearch] = useState("");
  const [drafts, setDrafts] = useState(null);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState(false);
  const [pendingDiscard, setPendingDiscard] = useState(null);
  const [discarding, setDiscarding] = useState(false);
  const [reloads, setReloads] = useState(0);

  // Typing waits a moment so each keystroke is not a request.
  useEffect(() => {
    const timer = setTimeout(() => {
      setSearch(searchText.trim());
    }, SEARCH_DELAY_MS);
    return () => clearTimeout(timer);
  }, [searchText]);

  useEffect(() => {
    let current = true;
    setLoading(true);
    listAnalyzerTypeDrafts(
      search,
      (data) => {
        if (!current) {
          return;
        }
        if (!Array.isArray(data)) {
          setDrafts(null);
          setLoadError(true);
        } else {
          setDrafts(data);
          setLoadError(false);
        }
        setLoading(false);
      },
      bridgeId,
    );
    return () => {
      current = false;
    };
  }, [search, reloads, bridgeId]);

  const reload = useCallback(() => setReloads((count) => count + 1), []);

  const confirmDiscard = () => {
    if (!pendingDiscard) {
      return;
    }
    setDiscarding(true);
    deleteAnalyzerTypeDraft(
      pendingDiscard.draftId,
      (response) => {
        setDiscarding(false);
        setPendingDiscard(null);
        if (!response?.discarded) {
          // A 405 means the server in front of the Bridge has no discard route.
          onError(
            response?.statusCode === 405
              ? intl.formatMessage({
                  id: "analyzerType.drafts.discard.error.unsupported",
                })
              : response?.error,
          );
          return;
        }
        reload();
      },
      bridgeId,
    );
  };

  const formatWhen = (draft) => {
    const date = new Date(draft.updatedAt);
    return Number.isNaN(date.getTime())
      ? draft.updatedAt
      : intl.formatDate(date, { dateStyle: "medium", timeStyle: "short" });
  };

  return (
    <div className="analyzer-type-drafts" data-testid="analyzer-type-drafts">
      <div className="analyzer-type-filters">
        <Search
          id="analyzer-type-draft-search"
          size="lg"
          labelText={intl.formatMessage({
            id: "analyzerType.drafts.search.label",
          })}
          placeholder={intl.formatMessage({
            id: "analyzerType.drafts.search.placeholder",
          })}
          value={searchText}
          onChange={(event) => setSearchText(event.target.value)}
        />
      </div>

      {loadError && (
        <ActionableNotification
          inline
          kind="error"
          lowContrast
          title={intl.formatMessage({ id: "analyzerType.drafts.loadError" })}
          subtitle={intl.formatMessage({
            id: "analyzerType.drafts.loadError.subtitle",
          })}
          actionButtonLabel={intl.formatMessage({ id: "common.retry" })}
          onActionButtonClick={reload}
        />
      )}

      {loading && !drafts ? (
        <div className="analyzer-type-page__loading">
          <Loading withOverlay={false} small />
        </div>
      ) : (
        !loadError && (
          <TableContainer>
            <Table>
              <TableHead>
                <TableRow>
                  <TableHeader>
                    <FormattedMessage id="analyzerType.drafts.column.name" />
                  </TableHeader>
                  <TableHeader>
                    <FormattedMessage id="analyzerType.column.status" />
                  </TableHeader>
                  <TableHeader>
                    <FormattedMessage id="analyzerType.drafts.column.updated" />
                  </TableHeader>
                  <TableHeader>
                    <FormattedMessage id="analyzerType.column.actions" />
                  </TableHeader>
                </TableRow>
              </TableHead>
              <TableBody>
                {!drafts || drafts.length === 0 ? (
                  <TableRow>
                    <TableCell colSpan={4}>
                      <p className="analyzer-type-page__empty">
                        <strong>
                          <FormattedMessage
                            id={
                              search
                                ? "analyzerType.drafts.emptySearch.title"
                                : "analyzerType.drafts.empty.title"
                            }
                          />
                        </strong>{" "}
                        <FormattedMessage
                          id={
                            search
                              ? "analyzerType.drafts.emptySearch.subtitle"
                              : "analyzerType.drafts.empty.subtitle"
                          }
                        />
                      </p>
                    </TableCell>
                  </TableRow>
                ) : (
                  drafts.map((draft) => (
                    <TableRow key={draft.draftId}>
                      <TableCell>{draft.displayName}</TableCell>
                      <TableCell>
                        <Tag type="blue" size="sm">
                          <FormattedMessage id="analyzerType.draft.inProgress" />
                        </Tag>
                      </TableCell>
                      <TableCell>
                        {intl.formatMessage(
                          { id: "analyzerType.drafts.updatedBy" },
                          { when: formatWhen(draft), user: draft.updatedBy },
                        )}
                      </TableCell>
                      <TableCell>
                        <div className="analyzer-type-drafts__actions">
                          <IconButton
                            kind="ghost"
                            size="sm"
                            align="left"
                            label={intl.formatMessage(
                              { id: "analyzerType.drafts.edit.label" },
                              { name: draft.displayName },
                            )}
                            onClick={() => onEdit(draft.draftId)}
                          >
                            <Edit />
                          </IconButton>
                          <IconButton
                            kind="ghost"
                            size="sm"
                            align="left"
                            label={intl.formatMessage(
                              { id: "analyzerType.drafts.discard.label" },
                              { name: draft.displayName },
                            )}
                            onClick={() => setPendingDiscard(draft)}
                          >
                            <TrashCan />
                          </IconButton>
                        </div>
                      </TableCell>
                    </TableRow>
                  ))
                )}
              </TableBody>
            </Table>
          </TableContainer>
        )
      )}

      {pendingDiscard && (
        <Modal
          open
          danger
          size="sm"
          modalHeading={intl.formatMessage({
            id: "analyzerType.drafts.discard.heading",
          })}
          primaryButtonText={intl.formatMessage({
            id: "analyzerType.drafts.discard.confirm",
          })}
          secondaryButtonText={intl.formatMessage({
            id: "analyzerType.button.cancel",
          })}
          primaryButtonDisabled={discarding}
          onRequestClose={() => setPendingDiscard(null)}
          onSecondarySubmit={() => setPendingDiscard(null)}
          onRequestSubmit={confirmDiscard}
        >
          <p>
            {intl.formatMessage(
              { id: "analyzerType.drafts.discard.body" },
              { name: pendingDiscard.displayName },
            )}
          </p>
        </Modal>
      )}
    </div>
  );
};

export default AnalyzerTypeDraftList;
