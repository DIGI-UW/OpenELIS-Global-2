import React, { useCallback, useContext, useEffect, useState } from "react";
import { useHistory, useParams } from "react-router-dom";
import {
  Button,
  Column,
  Grid,
  InlineNotification,
  Loading,
  Section,
  Tag,
} from "@carbon/react";
import { FormattedMessage, useIntl } from "react-intl";
import { getFromOpenElisServer } from "../../utils/Utils";
import PageBreadCrumb from "../../common/PageBreadCrumb";
import { AlertDialog } from "../../common/CustomNotification";
import { NotificationContext } from "../../layout/Layout";
import {
  DEFAULT_PANEL_SECTION,
  isValidPanelSection,
} from "./panelSectionConfig";
import PanelBasicInfoSection from "./sections/PanelBasicInfoSection";
import PanelTestsSection from "./sections/PanelTestsSection";
import PanelTerminologySection from "./sections/PanelTerminologySection";
import LocalizationSection from "./sections/LocalizationSection";
import { domainTagType } from "./PanelsList";

/**
 * OGC-224 — the Panel editor shell (FRS v2.2). Same editor-shell pattern as a
 * test, with a PANEL entity badge; sections are SideNav submenus (rendered by
 * AdminSideNav from panelSectionConfig), never in-page tabs. Routes:
 * /MasterListsPage/TestCatalogEditor/panel/<id>/<section> — `new` opens a
 * blank panel (create-in-place, Basic Info only until it exists).
 */
const PanelEditor = () => {
  const intl = useIntl();
  const history = useHistory();
  const { panelId, section } = useParams();
  const { notificationVisible } = useContext(NotificationContext);
  const basePath = history.location.pathname.startsWith("/admin")
    ? "/admin"
    : "/MasterListsPage";
  const isCreate = panelId === "new";

  const [panel, setPanel] = useState(null);
  const [loading, setLoading] = useState(!isCreate);
  // set when this editor session just created the panel — drives the FRS
  // "first test at creation auto-activates" rule in the Tests section
  const [justCreated, setJustCreated] = useState(false);

  const loadPanel = useCallback(() => {
    if (!panelId || isCreate) {
      return;
    }
    setLoading(true);
    getFromOpenElisServer(`/rest/test-catalog/panels/${panelId}`, (res) => {
      setLoading(false);
      setPanel(res || null);
    });
  }, [panelId, isCreate]);

  useEffect(loadPanel, [loadPanel]);

  // Canonicalize a missing/unknown section to basic-info, keeping deep links
  // fully formed (same contract as the test editor).
  useEffect(() => {
    if (!section || !isValidPanelSection(section)) {
      history.replace(
        `${basePath}/TestCatalogEditor/panel/${panelId}/${DEFAULT_PANEL_SECTION}`,
      );
    }
  }, [section, panelId, basePath, history]);

  const backToList = () =>
    history.push(`${basePath}/TestCatalogList?entity=panels`);

  const breadcrumbs = [
    { label: "home.label", link: "/" },
    { label: "breadcrums.admin.managment", link: "/MasterListsPage" },
    {
      label: "label.testCatalog.entity.panels",
      link: "/MasterListsPage/TestCatalogList?entity=panels",
    },
  ];

  const activeSection = isValidPanelSection(section)
    ? section
    : DEFAULT_PANEL_SECTION;

  return (
    <>
      {/* The sections raise their messages through NotificationContext; the
          page has to render the AlertDialog for them to reach the operator
          (app-wide pattern, as in the test editor). Without it every refusal
          this editor reports was invisible (OGC-1232). */}
      {notificationVisible === true && <AlertDialog />}
      <PageBreadCrumb breadcrumbs={breadcrumbs} />
      <Grid fullWidth>
        <Column lg={16} md={8} sm={4}>
          <Section>
            <div
              style={{
                display: "flex",
                alignItems: "center",
                gap: "0.75rem",
                flexWrap: "wrap",
              }}
            >
              <Button kind="ghost" size="sm" onClick={backToList}>
                ← <FormattedMessage id="label.panel.backToList" />
              </Button>
              <h3 style={{ margin: 0 }} data-testid="panel-editor-title">
                {isCreate
                  ? intl.formatMessage({ id: "title.panel.new" })
                  : panel?.name || ""}
              </h3>
              <Tag type="purple" size="sm">
                <FormattedMessage id="label.panel.tag" />
              </Tag>
              {!isCreate && panel?.domain && (
                <Tag type={domainTagType(panel.domain)} size="sm">
                  {intl.formatMessage({
                    id: `label.domain.${panel.domain}`,
                    defaultMessage: panel.domain,
                  })}
                </Tag>
              )}
              {!isCreate && panel?.loinc && (
                <code data-testid="panel-editor-loinc">{panel.loinc}</code>
              )}
            </div>
          </Section>
          {loading ? (
            <Loading small withOverlay={false} />
          ) : !isCreate && !panel ? (
            <InlineNotification
              kind="error"
              lowContrast
              hideCloseButton
              data-testid="panel-not-found"
              title={intl.formatMessage({ id: "label.panel.notFound" })}
            />
          ) : (
            <>
              {activeSection === "basic-info" && (
                <PanelBasicInfoSection
                  panel={panel}
                  isCreate={isCreate}
                  onSaved={(saved) => {
                    if (isCreate && saved?.id) {
                      // remember the create flow: the first test added in this
                      // editor session auto-activates the panel (FRS), never on
                      // later edits
                      setJustCreated(true);
                      history.replace(
                        `${basePath}/TestCatalogEditor/panel/${saved.id}/${DEFAULT_PANEL_SECTION}`,
                      );
                    } else {
                      setPanel(saved);
                    }
                  }}
                />
              )}
              {activeSection === "tests" && !isCreate && (
                <PanelTestsSection
                  panel={panel}
                  autoActivate={justCreated}
                  onSaved={(saved) => {
                    setJustCreated(false);
                    setPanel(saved);
                  }}
                />
              )}
              {activeSection === "terminology" && !isCreate && (
                <PanelTerminologySection panel={panel} onSaved={setPanel} />
              )}
              {/* Same section a test uses; a panel's name lives in the same
                  localization tables, reached through the panel's own bridge
                  endpoint. Not offered while creating: there is no panel to
                  hang translations off yet. */}
              {activeSection === "localization" && !isCreate && (
                <LocalizationSection
                  entity="panel"
                  entityId={panelId}
                  refsUrl={`/rest/test-catalog/panels/${panelId}/localization`}
                />
              )}
            </>
          )}
        </Column>
      </Grid>
    </>
  );
};

export default PanelEditor;
