package org.openelisglobal.analyzer.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.openelisglobal.analyzer.form.InstrumentDetailsRequest;
import org.openelisglobal.analyzer.valueholder.Analyzer;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.dictionarycategory.service.DictionaryCategoryService;
import org.openelisglobal.dictionarycategory.valueholder.DictionaryCategory;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.test.valueholder.TestSection;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InstrumentRegisterServiceImpl implements InstrumentRegisterService {

    private final AnalyzerService analyzerService;
    private final DictionaryService dictionaryService;
    private final DictionaryCategoryService dictionaryCategoryService;
    private final TestService testService;
    private final TestSectionService testSectionService;

    @Autowired
    public InstrumentRegisterServiceImpl(AnalyzerService analyzerService, DictionaryService dictionaryService,
            DictionaryCategoryService dictionaryCategoryService, TestService testService,
            TestSectionService testSectionService) {
        this.analyzerService = analyzerService;
        this.dictionaryService = dictionaryService;
        this.dictionaryCategoryService = dictionaryCategoryService;
        this.testService = testService;
        this.testSectionService = testSectionService;
    }

    @Override
    @Transactional(readOnly = true)
    public List<InstrumentKindOption> kinds() {
        DictionaryCategory category = dictionaryCategoryService.getDictionaryCategoryByName(KIND_CATEGORY);
        if (category == null || category.getId() == null) {
            return List.of();
        }
        List<Dictionary> entries = dictionaryService.getDictionaryEntriesByCategoryId(category.getId());
        if (entries == null) {
            return List.of();
        }
        return entries.stream()
                .sorted(Comparator
                        .comparing((Dictionary entry) -> entry.getSortOrder() == null ? 0 : entry.getSortOrder())
                        .thenComparing(Dictionary::getDictEntry, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(entry -> new InstrumentKindOption(entry.getId(), entry.getLocalAbbreviation(),
                        entry.getLocalizedName(), IActionConstants.YES.equals(entry.getIsActive())))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, InstrumentDetails> detailsByAnalyzerId() {
        Map<String, InstrumentKindOption> kinds = kindsById();
        Map<String, InstrumentDetails> details = new LinkedHashMap<>();
        for (Analyzer analyzer : analyzerService.getAll()) {
            details.put(analyzer.getId(), details(analyzer, kinds));
        }
        return details;
    }

    @Override
    @Transactional
    public InstrumentDetails createNotConnected(InstrumentDetailsRequest request, String actor) {
        String exactActor = requireActor(actor);
        analyzerService.lockRegister();
        Map<String, InstrumentKindOption> kinds = kindsById();
        List<Analyzer> register = analyzerService.getAll();
        Analyzer analyzer = new Analyzer();
        analyzer.ensureFhirUuid();
        analyzer.setSendsResults(false);
        analyzer.setStatus(Analyzer.AnalyzerStatus.INACTIVE);
        analyzer.setActive(false);
        describe(analyzer, require(request), kinds, register, true);
        analyzer.setSysUserId(exactActor);
        String id = analyzerService.insert(analyzer);
        if (analyzer.getId() == null) {
            analyzer.setId(id);
        }
        return details(analyzer, kinds);
    }

    @Override
    @Transactional
    public InstrumentDetails updateDetails(String analyzerId, InstrumentDetailsRequest request, String actor) {
        String exactActor = requireActor(actor);
        if (analyzerId == null || analyzerId.isBlank()) {
            throw new IllegalArgumentException("Analyzer ID is required");
        }
        analyzerService.lockRegister();
        Map<String, InstrumentKindOption> kinds = kindsById();
        List<Analyzer> register = analyzerService.getAll();
        Analyzer persisted = register.stream().filter(candidate -> analyzerId.trim().equals(candidate.getId()))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("Analyzer not found: " + analyzerId));
        // The audited service compares the update with the managed database object.
        Analyzer update = new Analyzer();
        BeanUtils.copyProperties(persisted, update);
        update.setTestUnitIds(new ArrayList<>(persisted.getTestUnitIds()));
        update.setUsedForTestIds(new ArrayList<>(persisted.getUsedForTestIds()));
        describe(update, require(request), kinds, register, !persisted.isSendsResults());
        update.setSysUserId(exactActor);
        analyzerService.update(update);
        return details(update, kinds);
    }

    @Override
    @Transactional
    public void requireFreeInRegister(String analyzerId, String name, String serialNumber, String kindId) {
        analyzerService.lockRegister();
        List<Analyzer> register = analyzerService.getAll();
        if (name != null && !name.isBlank()) {
            requireUniqueName(name.trim(), analyzerId, register);
        }
        requireUniqueSerial(blankToNull(serialNumber), kindId, analyzerId, register, kindsById());
    }

    /**
     * Sets what the request describes. {@code whole} is false for a connected
     * analyzer, whose name, lab units and tests come from its setup.
     */
    private void describe(Analyzer analyzer, InstrumentDetailsRequest request, Map<String, InstrumentKindOption> kinds,
            List<Analyzer> register, boolean whole) {
        String kindId = requireKind(request.getKindId(), analyzer.getKindId(), kinds);
        String serialNumber = blankToNull(request.getSerialNumber());
        if (whole) {
            String name = blankToNull(request.getName());
            if (name == null) {
                throw new AnalyzerRequestException("analyzer.instrument.error.nameRequired",
                        "An instrument needs a name");
            }
            requireUniqueName(name, analyzer.getId(), register);
            analyzer.setName(name);
            analyzer.setTestUnitIds(labUnits(request.getLabUnitIds()));
            analyzer.setUsedForTestIds(usedFor(request.getUsedForTestIds(), analyzer.getUsedForTestIds()));
        }
        requireUniqueSerial(serialNumber, kindId, analyzer.getId(), register, kinds);
        analyzer.setKindId(kindId);
        analyzer.setMakeModel(blankToNull(request.getMakeModel()));
        analyzer.setSerialNumber(serialNumber);
        analyzer.setAssetTag(blankToNull(request.getAssetTag()));
        analyzer.setLocation(blankToNull(request.getLocation()));
    }

    /**
     * The kind asked for. A new choice must be an active kind; an instrument keeps
     * a kind that has since been deactivated.
     */
    private static String requireKind(String requested, String current, Map<String, InstrumentKindOption> kinds) {
        String kindId = blankToNull(requested);
        if (kindId == null) {
            throw new AnalyzerRequestException("analyzer.instrument.error.kindRequired", "An instrument needs a kind");
        }
        InstrumentKindOption kind = kinds.get(kindId);
        if (kind == null || (!kind.active() && !kindId.equals(current))) {
            throw new AnalyzerRequestException("analyzer.instrument.error.kindUnknown",
                    "Choose one of the instrument kinds");
        }
        return kindId;
    }

    private static void requireUniqueName(String name, String ownId, List<Analyzer> register) {
        String wanted = name.toLowerCase(Locale.ROOT);
        boolean taken = register.stream()
                .filter(other -> other.getStatus() != Analyzer.AnalyzerStatus.RETIRED
                        && !Objects.equals(other.getId(), ownId) && other.getName() != null)
                .anyMatch(other -> other.getName().trim().toLowerCase(Locale.ROOT).equals(wanted));
        if (taken) {
            throw new AnalyzerRequestException("analyzer.instrument.error.nameTaken", Map.of("name", name),
                    "Another instrument in use is already named " + name);
        }
    }

    private static void requireUniqueSerial(String serialNumber, String kindId, String ownId, List<Analyzer> register,
            Map<String, InstrumentKindOption> kinds) {
        if (serialNumber == null) {
            return;
        }
        String wanted = serialNumber.toLowerCase(Locale.ROOT);
        String ownKind = effectiveKindId(kindId, kinds);
        boolean taken = register.stream()
                .filter(other -> other.getStatus() != Analyzer.AnalyzerStatus.RETIRED
                        && !Objects.equals(other.getId(), ownId) && other.getSerialNumber() != null)
                .filter(other -> Objects.equals(effectiveKindId(other.getKindId(), kinds), ownKind))
                .anyMatch(other -> other.getSerialNumber().trim().toLowerCase(Locale.ROOT).equals(wanted));
        if (taken) {
            throw new AnalyzerRequestException("analyzer.instrument.error.serialTaken",
                    Map.of("serialNumber", serialNumber),
                    "Another instrument of this kind in use already has serial number " + serialNumber);
        }
    }

    private List<String> labUnits(List<String> requested) {
        List<String> ids = distinct(requested);
        for (String id : ids) {
            TestSection unit = testSectionService.getTestSectionById(id);
            if (unit == null) {
                throw new AnalyzerRequestException("analyzer.instrument.error.labUnitUnknown",
                        "A lab unit does not exist: " + id);
            }
        }
        return ids;
    }

    /**
     * The tests asked for. A new test must be active; the instrument keeps a test
     * it already had that has since been deactivated.
     */
    private List<String> usedFor(List<String> requested, List<String> current) {
        List<String> ids = distinct(requested);
        if (ids.isEmpty()) {
            throw new AnalyzerRequestException("analyzer.instrument.error.usedForRequired",
                    "Name at least one test the instrument is used for");
        }
        Set<String> kept = current == null ? Set.of() : Set.copyOf(current);
        Map<String, Test> tests = testService.getTestsByIds(ids).stream()
                .collect(Collectors.toMap(Test::getId, Function.identity(), (first, second) -> first));
        for (String id : ids) {
            Test test = tests.get(id);
            if (test == null || (!test.isActive() && !kept.contains(id))) {
                throw new AnalyzerRequestException("analyzer.instrument.error.testUnknown",
                        "A test is not active: " + id);
            }
        }
        return ids;
    }

    private Map<String, InstrumentKindOption> kindsById() {
        Map<String, InstrumentKindOption> byId = new LinkedHashMap<>();
        kinds().forEach(kind -> byId.put(kind.id(), kind));
        return byId;
    }

    private static String effectiveKindId(String kindId, Map<String, InstrumentKindOption> kinds) {
        if (kindId != null) {
            return kindId;
        }
        return kinds.values().stream().filter(kind -> ANALYZER_KIND_CODE.equals(kind.code())).map(kind -> kind.id())
                .findFirst().orElse(null);
    }

    private static InstrumentDetails details(Analyzer analyzer, Map<String, InstrumentKindOption> kinds) {
        InstrumentKindOption kind = kinds.get(effectiveKindId(analyzer.getKindId(), kinds));
        boolean retired = analyzer.getStatus() == Analyzer.AnalyzerStatus.RETIRED;
        return new InstrumentDetails(analyzer.getId(), analyzer.getName(), analyzer.isSendsResults(),
                kind == null ? null : kind.id(), kind == null ? null : kind.code(), kind == null ? null : kind.label(),
                analyzer.getMakeModel(), analyzer.getSerialNumber(), analyzer.getAssetTag(), analyzer.getLocation(),
                analyzer.getTestUnitIds(), analyzer.isSendsResults() ? List.of() : analyzer.getUsedForTestIds(),
                analyzer.getStatus() == null ? null : analyzer.getStatus().name(),
                retired ? null : InstrumentServiceStatus.IN_SERVICE);
    }

    private static List<String> distinct(List<String> ids) {
        if (ids == null) {
            return List.of();
        }
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String id : ids) {
            if (id != null && !id.isBlank()) {
                normalized.add(id.trim());
            }
        }
        return List.copyOf(normalized);
    }

    private static InstrumentDetailsRequest require(InstrumentDetailsRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Instrument request is required");
        }
        return request;
    }

    private static String requireActor(String actor) {
        if (actor == null || actor.isBlank()) {
            throw new IllegalArgumentException("actor is required");
        }
        return actor.trim();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
