import type { ComponentType } from "react";

export interface NoPatientTagProps {
  reasonCode?: string | null;
  reason?: string | null;
  size?: "sm" | "md" | "lg";
}

declare const NoPatientTag: ComponentType<NoPatientTagProps>;
export default NoPatientTag;
