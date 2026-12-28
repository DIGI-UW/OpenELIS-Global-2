import React, {
  useEffect,
  useContext,
  type ComponentProps,
  type KeyboardEvent,
  type RefObject,
  type SyntheticEvent,
} from "react";
import {
  DataTable,
  TableContainer,
  Table,
  TableHead,
  TableExpandHeader,
  TableExpandRow,
  TableExpandedRow,
  TableRow,
  TableHeader,
  TableBody,
  TableCell,
  Button,
  Pagination,
  Link,
} from "@carbon/react";

import { FormattedMessage, useIntl } from "react-intl";
import { ChevronDown, Edit, TaskAdd } from "@carbon/icons-react";
import { getFromOpenElisServer } from "../utils/Utils";
import {
  serverPageArrowsProps,
  serverPaginationProps,
  type ServerPaging,
} from "../utils/serverPaging";
import ServerPageArrows from "../common/ServerPageArrows";
import CustomLabNumberInput from "../common/CustomLabNumberInput";
import {
  NotificationContext,
  type NotificationContextValue,
} from "../layout/contexts";
import { NotificationKinds } from "../common/CustomNotification";
import { externalOrderEntryPath } from "../order/externalOrder";
import type { ElectronicOrder, PageLoader } from "./types";

type LabNumberChange = Parameters<
  NonNullable<ComponentProps<typeof CustomLabNumberInput>["onChange"]>
>[0];

/** The lab number services answer with a status and a lab number or message. */
interface LabNumberResponse {
  status: boolean;
  body: string;
}

interface EOrderCell {
  id: string;
  value: string;
  info?: { header?: string };
}

interface EOrderRow {
  id: string;
  cells: EOrderCell[];
}

export interface EOrderProps {
  eOrders: ElectronicOrder[];
  setEOrders: (eOrders: ElectronicOrder[]) => void;
  eOrderRef?: RefObject<HTMLDivElement>;
  paging?: ServerPaging;
  serverPageSize?: number;
  loadPage?: PageLoader;
}

const EOrder = ({
  eOrders,
  setEOrders,
  eOrderRef,
  paging,
  serverPageSize,
  loadPage,
}: EOrderProps) => {
  const { setNotificationVisible, addNotification } = useContext(
    NotificationContext,
  ) as NotificationContextValue;

  const intl = useIntl();

  useEffect(() => {}, []);

  function openOrderEntry(externalOrderId: string, labNumber?: string) {
    window.open(externalOrderEntryPath(externalOrderId, labNumber), "_blank");
  }

  const handleLabNoGeneration = (e: SyntheticEvent, index: number) => {
    if (e) {
      e.preventDefault();
    }
    getFromOpenElisServer<LabNumberResponse>(
      "/rest/SampleEntryGenerateScanProvider",
      (res) => {
        handleGeneratedAccessionNo(res, index);
      },
    );
  };

  function handleGeneratedAccessionNo(
    res: LabNumberResponse | undefined,
    index: number,
  ) {
    if (res?.status) {
      const newEOrders = [...eOrders];
      newEOrders[index].labNo = res.body;
      setEOrders(newEOrders);
    }
  }

  function handleLabNo(
    e: LabNumberChange,
    rawVal: string | undefined,
    index: number,
  ) {
    const newEOrders = [...eOrders];
    newEOrders[index].labNo = rawVal ? rawVal : e?.target?.value;
    setEOrders(newEOrders);
  }

  function accessionNumberValidationResults(
    res: LabNumberResponse | undefined,
  ) {
    if (res?.status === false) {
      setNotificationVisible(true);
      addNotification({
        kind: NotificationKinds.error,
        title: intl.formatMessage({ id: "notification.title" }),
        message: res.body,
      });
    }
  }

  const handleLabNoValidation = (e: SyntheticEvent, index: number) => {
    const labNo = eOrders[index].labNo;
    if (labNo !== "") {
      getFromOpenElisServer(
        "/rest/SampleEntryAccessionNumberValidation?ignoreYear=false&ignoreUsage=false&field=labNo&accessionNumber=" +
          labNo,
        accessionNumberValidationResults,
      );
    }
  };

  const handleKeyPress = (event: KeyboardEvent, index: number) => {
    if (event.key === "Enter") {
      handleLabNoGeneration(event, index);
    }
  };

  const renderExpandedRow = (row: EOrderRow) => {
    const eOrderId = row.id;
    const electronicOrderUUID = eOrders.find((item) => {
      return item.id === eOrderId;
    })?.externalOrderId;
    if (!electronicOrderUUID) {
      return <></>;
    }
    const index = eOrders.findIndex((item) => {
      return item.id === eOrderId;
    });

    const hasRealizedStatus = row.cells.some(
      (cell) => cell.info?.header === "status" && cell.value === "Realized",
    );

    return (
      <>
        <div className="formInlineDiv">
          <CustomLabNumberInput
            name="labNo"
            value={eOrders[index].labNo || ""}
            onBlur={(e) => {
              handleLabNoValidation(e, index);
            }}
            onChange={(e, rawInput) => {
              handleLabNo(e, rawInput, index);
            }}
            onKeyPress={(e) => {
              handleKeyPress(e, index);
            }}
            disabled={hasRealizedStatus}
            labelText={intl.formatMessage({ id: "sample.label.labnumber" })}
            id="labNo"
            helperText={
              <>
                <FormattedMessage id="label.order.scan.text" />{" "}
                <Link
                  href="#"
                  disabled={hasRealizedStatus}
                  onClick={(e) => {
                    handleLabNoGeneration(e, index);
                  }}
                >
                  <FormattedMessage id="sample.label.labnumber.generate" />
                </Link>
              </>
            }
            className="inputText"
          />
          <span className="middleAlignVertical">
            <Button
              type="button"
              kind="tertiary"
              hasIconOnly={true}
              renderIcon={Edit}
              disabled={hasRealizedStatus}
              iconDescription={intl.formatMessage({
                id: "eorder.button.editOrder",
              })}
              onClick={() => {
                openOrderEntry(electronicOrderUUID, eOrders[index].labNo);
              }}
            />
            <Button
              type="button"
              kind="primary"
              hasIconOnly={true}
              renderIcon={TaskAdd}
              disabled={hasRealizedStatus}
              iconDescription={intl.formatMessage({
                id: "eorder.button.enterOrder",
              })}
              onClick={() => {
                openOrderEntry(electronicOrderUUID, eOrders[index].labNo);
              }}
            />
          </span>
        </div>
      </>
    );
  };

  const renderCell = (cell: EOrderCell, _row: EOrderRow) => {
    return <TableCell key={cell.id}>{cell.value}</TableCell>;
  };

  const createDataTable = (eOrdersCurrent: ElectronicOrder[]) => {
    const arrows = serverPageArrowsProps({
      paging,
      onPageRequest: (pageNumber) => loadPage?.(pageNumber),
    });
    return (
      <>
        {arrows.show && <ServerPageArrows {...arrows} />}
        <DataTable
          rows={eOrdersCurrent}
          headers={[
            {
              key: "requestDateDisplay",
              header: intl.formatMessage({ id: "eorder.requestDate" }),
            },
            {
              key: "patientLastName",
              header: intl.formatMessage({ id: "eorder.name.last" }),
            },
            {
              key: "patientFirstName",
              header: intl.formatMessage({ id: "eorder.name.first" }),
            },
            {
              key: "patientNationalId",
              header: intl.formatMessage({
                id: "eorder.id.national",
              }),
            },
            {
              key: "requestingFacility",
              header: intl.formatMessage({
                id: "eorder.facility.requesting",
              }),
            },
            {
              key: "priority",
              header: intl.formatMessage({
                id: "eorder.priority",
              }),
            },
            {
              key: "status",
              header: intl.formatMessage({
                id: "eorder.status",
              }),
            },
            {
              key: "testName",
              header: intl.formatMessage({
                id: "eorder.test.name",
              }),
            },
            {
              key: "referringLabNumber",
              header: intl.formatMessage({
                id: "eorder.labnumber.referring",
              }),
            },
            {
              key: "passportNumber",
              header: intl.formatMessage({
                id: "eorder.passport.number",
              }),
            },
            {
              key: "subjectNumber",
              header: intl.formatMessage({
                id: "eorder.id.subjectNumber",
              }),
            },
            {
              key: "labNumber",
              header: intl.formatMessage({
                id: "eorder.labNumber",
              }),
            },
          ]}
          isSortable
        >
          {({
            rows,
            headers,
            getHeaderProps,
            getRowProps,
            getTableProps,
            getTableContainerProps,
          }) => (
            <TableContainer
              title=""
              description=""
              {...getTableContainerProps()}
            >
              <Table {...getTableProps()}>
                <TableHead>
                  <TableRow>
                    <TableExpandHeader aria-label="expand row" />
                    {headers.map((header) => {
                      const { key, ...headerProps } = getHeaderProps({
                        header,
                      });
                      return (
                        <TableHeader key={key} {...headerProps}>
                          {header.header}
                        </TableHeader>
                      );
                    })}
                  </TableRow>
                </TableHead>
                <TableBody>
                  <>
                    {rows.map((row) => (
                      <React.Fragment key={row.id}>
                        <TableExpandRow
                          ariaLabel="row"
                          {...getRowProps({
                            row,
                          })}
                        >
                          {row.cells.map((cell) => renderCell(cell, row))}
                        </TableExpandRow>
                        <TableExpandedRow colSpan={headers.length + 1}>
                          {renderExpandedRow(row)}
                        </TableExpandedRow>
                      </React.Fragment>
                    ))}
                  </>
                </TableBody>
              </Table>
            </TableContainer>
          )}
        </DataTable>
        <Pagination
          {...serverPaginationProps({
            paging,
            rowsOnPage: eOrdersCurrent.length,
            pageSize: serverPageSize,
            onPageRequest: (pageNumber) => loadPage?.(pageNumber),
            intl,
          })}
        />
      </>
    );
  };

  return (
    <div ref={eOrderRef}>
      {eOrders.length > 0 && (
        <>
          <FormattedMessage id="eorder.instructions.enter1" /> <ChevronDown />{" "}
          <FormattedMessage id="eorder.instructions.enter2" /> <TaskAdd />{" "}
          <FormattedMessage id="eorder.instructions.enter3" /> <Edit />{" "}
          <FormattedMessage id="eorder.instructions.enter4" />
          <br></br>
          {createDataTable(eOrders)}
        </>
      )}
    </div>
  );
};

export default EOrder;
