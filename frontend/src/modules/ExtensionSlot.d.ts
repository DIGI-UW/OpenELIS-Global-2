import type { ComponentType, ReactNode } from "react";

export interface ExtensionSlotProps {
  name: string;
  context?: Record<string, unknown>;
  wrapper?: ComponentType<{ children?: ReactNode }>;
}

declare const ExtensionSlot: ComponentType<ExtensionSlotProps>;
export default ExtensionSlot;
