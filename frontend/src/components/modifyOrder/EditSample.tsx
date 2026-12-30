import React, {
  useEffect,
  useRef,
  useState,
  type ChangeEvent,
  type Dispatch,
  type MouseEvent,
  type SetStateAction,
} from "react";
import {
  Button,
  Link,
  Row,
  Stack,
  DataTable,
  TableContainer,
  Table,
  TableHead,
  TableRow,
  TableHeader,
  TableBody,
  TableCell,
  Pagination,
  Column,
  Checkbox,
  type DataTableCell,
  type DataTableRow,
  InlineNotification,
} from "@carbon/react";
import { Add } from "@carbon/react/icons";
import { getFromOpenElisServer } from "../utils/Utils";
import CustomDatePicker from "../common/CustomDatePicker";
import CustomTimePicker from "../common/CustomTimePicker";
import SampleType from "../addOrder/SampleType";
import {
  applySampleTypeUpdate,
  newSampleKey,
} from "../addOrder/sampleTypeUpdate";
import { FormattedMessage, useIntl } from "react-intl";
import { OrderCurrentTestsHeaders } from "../data/orderCurrentTestsHeaders";
import ExistingSampleTests from "./ExistingSampleTests";
import PendingSpecimensNotice from "./PendingSpecimensNotice";
import type {
  ElementError,
  IdValue,
  ModifyOrderForm,
  NewSample,
  OrderTest,
  SampleTypeUpdate,
} from "./types";

type CollectionField = "collectionDate" | "collectionTime";
type CellValue = string | boolean;

interface AvailableSample {
  sampleItemId?: string | null;
  accessionNumber: string;
  sampleType: string;
  sampleTypeId: string;
  tests: OrderTest[];
}

interface EditSampleProps {
  samples: NewSample[];
  setSamples: Dispatch<SetStateAction<NewSample[]>>;
  orderFormValues: ModifyOrderForm;
  setOrderFormValues: Dispatch<SetStateAction<ModifyOrderForm>>;
  error: ElementError;
}

/**
 * The row id of a test on Modify Order: the analysis for a current test, the
 * sample item and test for one that can be added. A test id alone repeats
 * whenever two samples carry the same test, which made those rows share one
 * React key and one checkbox, so ticking one ticked the other.
 */
export const editTestRowId = (test: OrderTest) =>
  test.analysisId
    ? "analysis-" + test.analysisId
    : "item-" + test.sampleItemId + "-test-" + test.testId;

/**
 * The order's available tests grouped by the existing sample they can be added
 * to. The server names the sample (accession number, sample type) on the first
 * row of each group only.
 */
export const availableTestsBySample = (possibleTests?: OrderTest[]) => {
  const groups: AvailableSample[] = [];
  (possibleTests || []).forEach((test) => {
    let group = groups.find((g) => g.sampleItemId === test.sampleItemId);
    if (!group) {
      group = {
        sampleItemId: test.sampleItemId,
        accessionNumber: "",
        sampleType: "",
        sampleTypeId: "",
        tests: [],
      };
      groups.push(group);
    }
    group.accessionNumber = group.accessionNumber || test.accessionNumber || "";
    group.sampleType = group.sampleType || test.sampleType || "";
    group.sampleTypeId = group.sampleTypeId || test.sampleTypeId || "";
    group.tests.push(test);
  });
  return groups;
};

const EditSample = (props: EditSampleProps) => {
  const { samples, setSamples, orderFormValues, setOrderFormValues, error } =
    props;

  const componentMounted = useRef(false);

  const intl = useIntl();

  const [elementsCounter, setElementsCounter] = useState(0);
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(5);

  const [rejectSampleReasons, setRejectSampleReasons] = useState<
    IdValue[] | undefined
  >([]);

  const handleAddNewSample = () => {
    let updateSamples = [...samples];
    let count = elementsCounter + 1;
    updateSamples.push({
      key: newSampleKey(),
      index: count,
      sampleRejected: false,
      rejectionReason: "",
      requestReferralEnabled: false,
      referralItems: [],
      sampleTypeId: "",
      sampleXML: null,
      panels: [],
      tests: [],
    });
    setSamples(updateSamples);
    setElementsCounter(count);
  };
  const formatTestsObject = (tests: OrderTest[]) => {
    return tests.map((test) => {
      test.id = editTestRowId(test);
      if (!test.accessionNumber) {
        test.accessionNumber = "";
      }
      if (!test.sampleType) {
        test.sampleType = "";
      }
      if (!test.collectionDate) {
        test.collectionDate = "";
      }
      if (!test.collectionTime) {
        test.collectionTime = "";
      }
      return test as OrderTest & { id: string };
    });
  };
  const setTestsAdded = (
    sampleItemId: OrderTest["sampleItemId"],
    testIds: string[],
    add: boolean,
  ) => {
    const ids = new Set(testIds);
    setOrderFormValues({
      ...orderFormValues,
      possibleTests: (orderFormValues.possibleTests || []).map((test) =>
        test.sampleItemId === sampleItemId && ids.has(test.testId)
          ? { ...test, add }
          : test,
      ),
    });
  };

  const handleChecked = (e: ChangeEvent<HTMLInputElement>, rowId: string) => {
    var tests;
    var updatedTests;
    if (e.currentTarget.name === "removeSample") {
      tests = orderFormValues.existingTests;
      updatedTests = tests.map((test) => {
        if (editTestRowId(test) === rowId) {
          return { ...test, removeSample: e.currentTarget.checked };
        }
        {
          return test;
        }
      });
      setOrderFormValues({
        ...orderFormValues,
        existingTests: updatedTests,
      });
    } else if (e.currentTarget.name === "canceled") {
      tests = orderFormValues.existingTests;
      updatedTests = tests.map((test) => {
        if (editTestRowId(test) === rowId) {
          return { ...test, canceled: e.currentTarget.checked };
        }
        {
          return test;
        }
      });
      setOrderFormValues({
        ...orderFormValues,
        existingTests: updatedTests,
      });
    }
  };

  const handleCollectionChange = (
    rowId: string,
    field: CollectionField,
    value: string,
  ) => {
    const changedRow = orderFormValues.existingTests.find(
      (test) => editTestRowId(test) === rowId,
    );
    if (!value || !changedRow || (changedRow[field] || "") === value) {
      return;
    }
    const tubeRows = orderFormValues.existingTests.filter(
      (test) => test.sampleItemId === changedRow.sampleItemId,
    );
    const tubeValue = (name: CollectionField) =>
      tubeRows.map((test) => test[name]).find((current) => current) || "";
    const collection = {
      collectionDate: tubeValue("collectionDate"),
      collectionTime: tubeValue("collectionTime"),
      [field]: value,
    };
    setOrderFormValues({
      ...orderFormValues,
      existingTests: orderFormValues.existingTests.map((test) =>
        test.sampleItemId === changedRow.sampleItemId
          ? { ...test, ...collection, sampleItemChanged: true }
          : test,
      ),
    });
  };

  const sampleTypeObject = (object: SampleTypeUpdate) => {
    setSamples((currentSamples) =>
      applySampleTypeUpdate(currentSamples, object),
    );
  };

  const handlePageChange = (pageInfo: { page: number; pageSize: number }) => {
    if (page != pageInfo.page) {
      setPage(pageInfo.page);
    }

    if (pageSize != pageInfo.pageSize) {
      setPageSize(pageInfo.pageSize);
    }
  };

  const fetchRejectSampleReasons = (res: IdValue[] | undefined) => {
    if (componentMounted.current) {
      setRejectSampleReasons(res);
    }
  };

  const handleRemoveSample = (e: MouseEvent, sample: NewSample) => {
    e.preventDefault();
    let filtered = samples.filter(function (element) {
      return element !== sample;
    });
    setSamples(filtered);
  };

  useEffect(() => {
    componentMounted.current = true;
    getFromOpenElisServer(
      "/rest/displayList/REJECTION_REASONS",
      fetchRejectSampleReasons,
    );
    window.scrollTo(0, 0);
    return () => {
      componentMounted.current = false;
    };
  }, []);

  useEffect(() => {
    getFromOpenElisServer(
      "/rest/displayList/REJECTION_REASONS",
      fetchRejectSampleReasons,
    );
    window.scrollTo(0, 0);
    return () => {
      componentMounted.current = false;
    };
  }, []);

  const renderCell = (
    cell: DataTableCell<CellValue>,
    row: DataTableRow<CellValue[]>,
  ) => {
    var accession = row.cells.find(
      (e) => e.info.header === "accessionNumber",
    )!.value;
    if (cell.info.header === "accessionNumber") {
      return <TableCell key={cell.id}>{cell.value}</TableCell>;
    } else if (cell.info.header === "sampleType") {
      return <TableCell key={cell.id}>{cell.value}</TableCell>;
    } else if (cell.info.header === "collectionDate") {
      return (
        <TableCell key={cell.id}>
          <CustomDatePicker
            id={cell.id + cell.info.header}
            labelText=""
            value={cell.value as string}
            updateStateValue={true}
            disallowFutureDate={true}
            onChange={(date: string) =>
              handleCollectionChange(row.id, "collectionDate", date)
            }
          />
        </TableCell>
      );
    } else if (cell.info.header === "collectionTime") {
      return (
        <TableCell key={cell.id}>
          <CustomTimePicker
            id={cell.id + cell.info.header}
            labelText=""
            value={cell.value}
            onChange={(time: string) =>
              handleCollectionChange(row.id, "collectionTime", time)
            }
          />
        </TableCell>
      );
    } else if (cell.info.header === "removeSample") {
      return accession !== "" ? (
        <TableCell key={cell.id}>
          <Checkbox
            id={cell.id + cell.info.header}
            labelText=""
            name="removeSample"
            checked={cell.value as boolean}
            onChange={(e) => handleChecked(e, row.id)}
          ></Checkbox>
        </TableCell>
      ) : (
        <TableCell key={cell.id}></TableCell>
      );
    } else if (cell.info.header === "testName") {
      return <TableCell key={cell.id}>{cell.value}</TableCell>;
    } else if (cell.info.header === "hasResults") {
      return (
        <TableCell key={cell.id}>
          <Checkbox
            id={cell.id + cell.info.header}
            labelText=""
            checked={cell.value as boolean}
          ></Checkbox>
        </TableCell>
      );
    } else if (cell.info.header === "canceled") {
      return (
        <TableCell key={cell.id}>
          <Checkbox
            id={cell.id + cell.info.header}
            labelText=""
            name="canceled"
            checked={cell.value as boolean}
            onChange={(e) => handleChecked(e, row.id)}
          ></Checkbox>
        </TableCell>
      );
    } else {
      return <TableCell key={cell.id}></TableCell>;
    }
  };

  const availableSamples = availableTestsBySample(
    orderFormValues.possibleTests,
  );

  return (
    <>
      <PendingSpecimensNotice labNumber={orderFormValues.accessionNumber} />
      <div className="orderLegendBody">
        <Column lg={16}>
          <DataTable
            rows={formatTestsObject(orderFormValues.existingTests)}
            headers={OrderCurrentTestsHeaders(intl)}
            isSortable
          >
            {({ rows, headers, getHeaderProps, getTableProps }) => (
              <TableContainer
                title={intl.formatMessage({ id: "currentests.title" })}
              >
                <Table {...getTableProps()}>
                  <TableHead>
                    <TableRow>
                      {headers.map((header) => (
                        <TableHeader {...getHeaderProps({ header })}>
                          {header.header}
                        </TableHeader>
                      ))}
                    </TableRow>
                  </TableHead>
                  <TableBody>
                    <>
                      {rows
                        .slice((page - 1) * pageSize)
                        .slice(0, pageSize)
                        .map((row) => (
                          <TableRow key={row.id}>
                            {row.cells.map((cell) => renderCell(cell, row))}
                          </TableRow>
                        ))}
                    </>
                  </TableBody>
                </Table>
              </TableContainer>
            )}
          </DataTable>
          <Pagination
            onChange={handlePageChange}
            page={page}
            pageSize={pageSize}
            pageSizes={[5, 10, 20, 30]}
            totalItems={orderFormValues.existingTests.length}
            forwardText={intl.formatMessage({ id: "pagination.forward" })}
            backwardText={intl.formatMessage({ id: "pagination.backward" })}
            itemRangeText={(min, max, total) =>
              intl.formatMessage(
                { id: "pagination.item-range" },
                { min: min, max: max, total: total },
              )
            }
            itemsPerPageText={intl.formatMessage({
              id: "pagination.items-per-page",
            })}
            itemText={(min, max) =>
              intl.formatMessage(
                { id: "pagination.item" },
                { min: min, max: max },
              )
            }
            pageNumberText={intl.formatMessage({
              id: "pagination.page-number",
            })}
            pageRangeText={(_current, total) =>
              intl.formatMessage(
                { id: "pagination.page-range" },
                { total: total },
              )
            }
            pageText={(page, pagesUnknown) =>
              intl.formatMessage(
                { id: "pagination.page" },
                { page: pagesUnknown ? "" : page },
              )
            }
          />
        </Column>
      </div>
      <div className="orderLegendBody" data-testid="available-tests">
        <h3>
          <FormattedMessage id="availabletests.title" />
        </h3>
        {availableSamples.length === 0 &&
          (orderFormValues.existingTests || []).length > 0 && (
            <InlineNotification
              kind="info"
              lowContrast
              hideCloseButton
              title={intl.formatMessage({ id: "availabletests.none" })}
            />
          )}
        {availableSamples.map((sample, index) => (
          <ExistingSampleTests
            key={"available-" + (sample.sampleItemId || index)}
            sampleItemId={sample.sampleItemId}
            accessionNumber={sample.accessionNumber}
            sampleType={sample.sampleType}
            sampleTypeId={sample.sampleTypeId}
            tests={sample.tests}
            onAddChange={(testIds, add) =>
              setTestsAdded(sample.sampleItemId, testIds, add)
            }
          />
        ))}
      </div>
      <Stack gap={10}>
        <div className="orderLegendBody">
          <h3>
            <FormattedMessage id="order.label.add" />
          </h3>
          {samples.map((sample, i) => {
            return (
              <div className="sampleType" key={sample.key ?? i}>
                <h4>
                  <FormattedMessage id="label.button.sample" /> {i + 1}
                </h4>
                <Link href="#" onClick={(e) => handleRemoveSample(e, sample)}>
                  {<FormattedMessage id="sample.remove.action" />}
                </Link>
                <SampleType
                  index={i}
                  rejectSampleReasons={rejectSampleReasons}
                  sample={sample}
                  setSample={(newSample: NewSample) => {
                    let newSamples = [...samples];
                    newSamples[i] = newSample;
                    setSamples(newSamples);
                  }}
                  sampleTypeObject={sampleTypeObject}
                  error={error}
                />
              </div>
            );
          })}
          <Row>
            <div className="inlineDiv">
              <Button onClick={handleAddNewSample}>
                {<FormattedMessage id="sample.add.action" />}
                &nbsp; &nbsp;
                <Add size={16} />
              </Button>
            </div>
          </Row>
        </div>
      </Stack>
    </>
  );
};

export default EditSample;
