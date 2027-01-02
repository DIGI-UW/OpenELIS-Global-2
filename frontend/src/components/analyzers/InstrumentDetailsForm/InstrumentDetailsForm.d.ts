import type { ComponentType } from "react";
import type { Analyzer } from "../types";
import type {
  InstrumentKind,
  InstrumentTestOption,
} from "../../../services/analyzerService";

export interface InstrumentDetailsFormProps {
  instrument: Analyzer | null;
  kinds: InstrumentKind[];
  labUnits: Array<{ id: string | number; name: string }>;
  testOptions: InstrumentTestOption[];
  onSaved: (name: string) => void;
  onCancel: () => void;
}

declare const InstrumentDetailsForm: ComponentType<InstrumentDetailsFormProps>;

export default InstrumentDetailsForm;
