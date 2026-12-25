import React, { useState, useEffect, useContext } from "react";
import {
  Grid,
  Column,
  TextInput,
  Button,
  Tile,
  Form,
  InlineNotification,
} from "@carbon/react";
import { useIntl } from "react-intl";
import { getFromOpenElisServer, postToOpenElisServer } from "../utils/Utils";
import { ConfigurationContext } from "../layout/contexts";
import UserSessionDetailsContext from "../../UserSessionDetailsContext";

interface DepartmentOption {
  id: string;
  value: string;
}

interface LandingConfigurationContext {
  configurationProperties: {
    REQUIRE_LAB_UNIT_AT_LOGIN?: string;
  };
}

interface LandingUserSessionContext {
  userSessionDetails: {
    loginLabUnit?: string | boolean;
  };
}

/**
 * Asks a user who must pick a lab unit at login for one, saves it to their
 * session, and only then sends them back where they came from: leaving before
 * the save answers can cancel it, and the next page would send them here again.
 */
const LandingPage: React.FC = () => {
  const intl = useIntl();
  const [departments, setDepartments] = useState<DepartmentOption[]>([]);
  const [filteredDepartments, setFilteredDepartments] = useState<
    DepartmentOption[]
  >([]);
  const [selectedDepartment, setSelectedDepartment] = useState("");
  const [saving, setSaving] = useState(false);
  const [saveFailed, setSaveFailed] = useState(false);
  const [searchTerm, setSearchTerm] = useState("");
  const { configurationProperties } = useContext(
    ConfigurationContext,
  ) as LandingConfigurationContext;
  const { userSessionDetails } = useContext(
    UserSessionDetailsContext,
  ) as LandingUserSessionContext;

  useEffect(() => {
    if (
      configurationProperties.REQUIRE_LAB_UNIT_AT_LOGIN === "false" ||
      userSessionDetails.loginLabUnit
    ) {
      const refererUrl = document.referrer;
      if (refererUrl.endsWith("/landing")) {
        window.location.href = "/";
      } else {
        window.location.href = refererUrl;
      }
    }
    getFromOpenElisServer("/rest/user-test-sections/ALL", (response) => {
      setDepartments(response);
      setFilteredDepartments(response);
    });
  }, []);

  const handleSearch = (event: React.ChangeEvent<HTMLInputElement>) => {
    const term = event.target.value.toLowerCase();
    setSearchTerm(term);
    setFilteredDepartments(
      departments.filter((dept) => dept.value.toLowerCase().includes(term)),
    );
  };

  const handleDepartmentSelect = (departmentId: string) => {
    setSelectedDepartment(departmentId);
  };

  const returnToReferrer = () => {
    const refererUrl = document.referrer;
    if (!refererUrl || refererUrl.endsWith("/landing")) {
      window.location.href = "/";
    } else {
      window.location.href = refererUrl;
    }
  };

  const handleContinue = () => {
    if (!selectedDepartment) {
      return;
    }
    setSaving(true);
    setSaveFailed(false);
    postToOpenElisServer(
      "/rest/setUserLoginLabUnit/" + selectedDepartment,
      {},
      handleLabUnitSaved,
    );
  };

  const handleLabUnitSaved = (status: number) => {
    setSaving(false);
    if (status === 200) {
      returnToReferrer();
    } else {
      setSaveFailed(true);
    }
  };

  return (
    <Grid
      fullWidth
      className="landing-page"
      style={{
        minHeight: "100vh",
        display: "flex",
        justifyContent: "center",
        alignItems: "center",
        padding: "1rem",
        backgroundColor: "#f0f4f8",
      }}
    >
      <Column
        lg={8}
        md={6}
        sm={4}
        className="landing-page-column"
        style={{
          display: "flex",
          justifyContent: "center",
          alignItems: "center",
          maxWidth: "500px",
          width: "100%",
        }}
      >
        <Tile
          style={{
            padding: "2rem",
            textAlign: "center",
            width: "100%",
            maxWidth: "500px",
            backgroundColor: "white",
            borderRadius: "12px",
            boxShadow: "0 4px 12px rgba(0, 0, 0, 0.1)",
          }}
        >
          <h2>{intl.formatMessage({ id: "landing.labUnit.welcome" })}</h2>
          <p>{intl.formatMessage({ id: "landing.labUnit.prompt" })}</p>
          <Form>
            <TextInput
              id="department-search"
              labelText={intl.formatMessage({ id: "landing.labUnit.search" })}
              value={searchTerm}
              onChange={handleSearch}
              light
            />
            <div
              className="department-list"
              style={{
                maxHeight: "400px",
                overflowY: "auto",
                marginTop: "1rem",
                marginBottom: "1rem",
                textAlign: "left",
                border: "1px solid #e0e0e0",
                borderRadius: "4px",
                padding: "0.5rem",
                backgroundColor: "#f9f9f9",
              }}
            >
              {filteredDepartments?.map((dept) => (
                <div
                  key={dept.id}
                  className={`department-item ${
                    selectedDepartment === dept.id ? "selected" : ""
                  }`}
                  style={{
                    padding: "0.75rem",
                    cursor: "pointer",
                    borderRadius: "4px",
                    marginBottom: "0.5rem",
                    backgroundColor:
                      selectedDepartment === dept.id ? "#c6c6c6" : "inherit",
                    borderColor:
                      selectedDepartment === dept.id
                        ? "#0f62fe"
                        : "transparent",
                    transition: "background-color 0.3s, border-color 0.3s",
                  }}
                  onClick={() => handleDepartmentSelect(dept.id)}
                >
                  {dept.value}
                </div>
              ))}
            </div>
            {/* <Checkbox
              id="remember-choice"
              labelText="Remember my choice"
              checked={rememberChoice}
              onChange={(e) => setRememberChoice(e.target.checked)}
            /> */}
            {saveFailed && (
              <InlineNotification
                kind="error"
                lowContrast
                hideCloseButton
                title={intl.formatMessage({ id: "landing.labUnit.saveFailed" })}
              />
            )}
            <Button
              onClick={handleContinue}
              disabled={!selectedDepartment || saving}
              style={{ marginTop: "1rem", width: "100%", maxWidth: "100%" }}
            >
              {intl.formatMessage({ id: "landing.labUnit.continue" })}
            </Button>
          </Form>
        </Tile>
      </Column>
    </Grid>
  );
};

export default LandingPage;
