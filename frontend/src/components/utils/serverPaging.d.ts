import type { ComponentProps } from "react";
import type { Pagination } from "@carbon/react";
import type { IntlShape } from "react-intl";

/** The page the server sent, as announced under `paging` on its responses. */
export interface ServerPaging {
  currentPage?: number | string | null;
  totalPages?: number | string | null;
}

type Paging = ServerPaging | null | undefined;

export function serverPageSizeOf(
  paging: Paging,
  rowsOnPage: number,
  previousSize?: number,
): number | undefined;

export function hasServerPages(paging: Paging): boolean;

export function serverPageArrowsProps(options: {
  paging: Paging;
  onPageRequest: (pageNumber: number) => void;
}): {
  show: boolean;
  currentPage: number;
  totalPages: number;
  onPrevious: () => void;
  onNext: () => void;
  previousDisabled: boolean;
  nextDisabled: boolean;
};

export function serverPaginationProps(options: {
  paging: Paging;
  rowsOnPage: number;
  pageSize?: number;
  onPageRequest: (pageNumber: number) => void;
  intl: IntlShape;
}): ComponentProps<typeof Pagination> & { key: string };
