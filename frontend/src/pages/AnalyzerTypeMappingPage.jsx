import React from "react";
import { useLocation } from "react-router-dom";
import AnalyzerTypeMappingEditor from "../components/analyzers/AnalyzerTypeMapping/AnalyzerTypeMappingEditor";

// The mapping, adoption and type defaults screens all render this page. A key
// per screen gives each its own editor, so one screen never shows another's
// mapping while its own loads.
const AnalyzerTypeMappingPage = () => {
  const { pathname } = useLocation();
  return <AnalyzerTypeMappingEditor key={pathname} />;
};

export default AnalyzerTypeMappingPage;
