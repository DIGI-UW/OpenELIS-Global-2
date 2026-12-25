package org.openelisglobal.distributionlist.controller.rest;

import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.common.rest.BaseRestController;
import org.openelisglobal.common.services.StaleSaveGuard;
import org.openelisglobal.common.util.ControllerUtills;
import org.openelisglobal.distributionlist.service.DistributionListMemberService;
import org.openelisglobal.distributionlist.service.DistributionListService;
import org.openelisglobal.distributionlist.service.DistributionListSummary;
import org.openelisglobal.distributionlist.valueholder.DistributionList;
import org.openelisglobal.distributionlist.valueholder.DistributionListMember;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * OGC-1506 FR-B7: the Distribution Lists page. Lists and their members are
 * created, edited and deactivated here; neither is ever deleted, so this
 * resource offers no DELETE (design-addendum MUST D).
 *
 * <p>
 * Upkeep needs {@code distribution_list:manage}; until the privilege catalogue
 * of PR #3443 ships, Global Administrator stands in for it, as for the other
 * Notifications pages (FRS, Access).
 *
 * <p>
 * A refused save answers 400 with the field and the message key the page shows;
 * a save against an older version answers 409 {@code conflict: stale}; a name
 * another list already has answers 409 {@code conflict: nameTaken}.
 */
@RestController
@RequestMapping("/rest/notification/distribution-lists")
@PreAuthorize("hasRole('ADMIN')")
public class DistributionListRestController extends BaseRestController {

    static final int NAME_MAX = 100;
    static final int DESCRIPTION_MAX = 500;
    static final int EMAIL_MAX = 100;
    static final int PHONE_MAX = 20;

    private static final Pattern PHONE_CHARACTERS = Pattern.compile("\\+?[0-9 ()-]+");
    private static final int PHONE_MIN_DIGITS = 6;
    private static final int PHONE_MAX_DIGITS = 15;
    private static final String NAME_INDEX = "uq_distribution_list_name";

    private final DistributionListService listService;

    private final DistributionListMemberService memberService;

    public DistributionListRestController(DistributionListService listService,
            DistributionListMemberService memberService) {
        this.listService = listService;
        this.memberService = memberService;
    }

    /** Create and update payload for a list. */
    public static class ListRequest {
        /** The version token GET returned; an older one is refused as stale. */
        public String version;
        public String name;
        public String description;
        public Boolean mayReceiveIdentifiers;
        public Boolean active;
    }

    /** Create and update payload for a member. */
    public static class MemberRequest {
        /** The version token GET returned; an older one is refused as stale. */
        public String version;
        public String name;
        public String email;
        public String phone;
        public Boolean active;
    }

    /** A list as the table shows it. */
    public static class ListDto {
        public String id;
        public String version;
        public String name;
        public String description;
        public Boolean mayReceiveIdentifiers;
        public Boolean active;
        /** Members who receive alerts; inactive members are not counted. */
        public long activeMemberCount;
        /** The alert rules that are on and alert this list. */
        public List<DistributionListSummary.RuleUse> usedBy;

        static ListDto of(DistributionListSummary summary) {
            return fill(new ListDto(), summary);
        }

        static <T extends ListDto> T fill(T dto, DistributionListSummary summary) {
            DistributionList list = summary.list();
            dto.id = list.getId();
            dto.version = StaleSaveGuard.token(list.getLastupdated());
            dto.name = list.getName();
            dto.description = list.getDescription();
            dto.mayReceiveIdentifiers = list.getMayReceiveIdentifiers();
            dto.active = list.getActive();
            dto.activeMemberCount = summary.activeMemberCount();
            dto.usedBy = summary.usedBy();
            return dto;
        }
    }

    /** An open list: the table's row plus every member, active or not. */
    public static class ListDetailDto extends ListDto {
        public List<MemberDto> members;
    }

    public static class MemberDto {
        public String id;
        public String version;
        public String name;
        public String email;
        public String phone;
        public Boolean active;

        static MemberDto of(DistributionListMember member) {
            MemberDto dto = new MemberDto();
            dto.id = member.getId();
            dto.version = StaleSaveGuard.token(member.getLastupdated());
            dto.name = member.getName();
            dto.email = member.getEmail();
            dto.phone = member.getPhone();
            dto.active = member.getActive();
            return dto;
        }
    }

    /** A save the page must correct: which field, and the message key to show. */
    static final class Refusal extends RuntimeException {
        private static final long serialVersionUID = 1L;
        final String field;
        final String messageKey;
        final Map<String, Object> messageArgs;

        Refusal(String field, String messageKey, Map<String, Object> messageArgs) {
            super(field + ": " + messageKey);
            this.field = field;
            this.messageKey = messageKey;
            this.messageArgs = messageArgs;
        }
    }

    @ExceptionHandler(Refusal.class)
    public ResponseEntity<Map<String, Object>> refused(Refusal refusal) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", HttpStatus.BAD_REQUEST.value());
        body.put("field", refusal.field);
        body.put("messageKey", refusal.messageKey);
        body.put("messageArgs", refusal.messageArgs);
        return ResponseEntity.badRequest().body(body);
    }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public List<ListDto> lists() {
        return listService.getSummaries().stream().map(ListDto::of).collect(Collectors.toList());
    }

    @GetMapping(value = "/{listId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ListDetailDto list(@PathVariable String listId) {
        return detail(requireSummary(listId));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> create(@RequestBody ListRequest body, HttpServletRequest request) {
        validate(body);
        String name = body.name.trim();
        if (listService.getByNameIgnoreCase(name) != null) {
            return nameTaken(name);
        }
        DistributionList list = new DistributionList();
        apply(list, body);
        list.setActive(body.active == null ? Boolean.TRUE : body.active);
        list.setSysUserId(ControllerUtills.getSysUserId(request));
        try {
            listService.insert(list);
        } catch (RuntimeException e) {
            if (refusedByTheNameIndex(e)) {
                return nameTaken(name);
            }
            throw e;
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(ListDto.of(requireSummary(list.getId())));
    }

    @PutMapping(value = "/{listId}", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> update(@PathVariable String listId, @RequestBody ListRequest body,
            HttpServletRequest request) {
        DistributionList list = requireSummary(listId).list();
        if (StaleSaveGuard.isStale(body.version, list.getLastupdated())) {
            return stale(list.getLastupdated());
        }
        validate(body);
        String name = body.name.trim();
        DistributionList sameName = listService.getByNameIgnoreCase(name);
        if (sameName != null && !sameName.getId().equals(listId)) {
            return nameTaken(name);
        }
        apply(list, body);
        if (body.active != null) {
            list.setActive(body.active);
        }
        list.setSysUserId(ControllerUtills.getSysUserId(request));
        try {
            listService.update(list);
        } catch (RuntimeException e) {
            if (refusedByTheNameIndex(e)) {
                return nameTaken(name);
            }
            if (StaleSaveGuard.isOptimisticLockFailure(e)) {
                return stale(requireSummary(listId).list().getLastupdated());
            }
            throw e;
        }
        return ResponseEntity.ok(ListDto.of(requireSummary(listId)));
    }

    @PostMapping(value = "/{listId}/members", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> addMember(@PathVariable String listId, @RequestBody MemberRequest body,
            HttpServletRequest request) {
        requireSummary(listId);
        validate(body);
        DistributionListMember member = new DistributionListMember();
        member.setListId(listId);
        apply(member, body);
        member.setActive(body.active == null ? Boolean.TRUE : body.active);
        member.setSysUserId(ControllerUtills.getSysUserId(request));
        memberService.insert(member);
        return ResponseEntity.status(HttpStatus.CREATED).body(MemberDto.of(requireMember(listId, member.getId())));
    }

    @PutMapping(value = "/{listId}/members/{memberId}", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> updateMember(@PathVariable String listId, @PathVariable String memberId,
            @RequestBody MemberRequest body, HttpServletRequest request) {
        DistributionListMember member = requireMember(listId, memberId);
        if (StaleSaveGuard.isStale(body.version, member.getLastupdated())) {
            return stale(member.getLastupdated());
        }
        validate(body);
        apply(member, body);
        if (body.active != null) {
            member.setActive(body.active);
        }
        member.setSysUserId(ControllerUtills.getSysUserId(request));
        try {
            memberService.update(member);
        } catch (RuntimeException e) {
            if (StaleSaveGuard.isOptimisticLockFailure(e)) {
                return stale(requireMember(listId, memberId).getLastupdated());
            }
            throw e;
        }
        return ResponseEntity.ok(MemberDto.of(requireMember(listId, memberId)));
    }

    private ListDetailDto detail(DistributionListSummary summary) {
        ListDetailDto dto = ListDto.fill(new ListDetailDto(), summary);
        dto.members = memberService.getByListId(summary.list().getId()).stream().map(MemberDto::of)
                .collect(Collectors.toList());
        return dto;
    }

    private DistributionListSummary requireSummary(String listId) {
        DistributionListSummary summary = listService.getSummary(listId);
        if (summary == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Distribution list not found: " + listId);
        }
        return summary;
    }

    private DistributionListMember requireMember(String listId, String memberId) {
        requireSummary(listId);
        return memberService.getByListId(listId).stream().filter(m -> m.getId().equals(memberId)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Member not found on this list: " + memberId));
    }

    private static ResponseEntity<Object> stale(java.sql.Timestamp current) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", HttpStatus.CONFLICT.value());
        body.put("conflict", "stale");
        body.put("messageKey", "error.staleSave.section");
        body.put("version", StaleSaveGuard.token(current));
        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }

    private static ResponseEntity<Object> nameTaken(String name) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", HttpStatus.CONFLICT.value());
        body.put("conflict", "nameTaken");
        body.put("field", "name");
        body.put("messageKey", "admin.notifications.lists.nameTaken");
        body.put("messageArgs", Map.of("name", name));
        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }

    /**
     * Two saves of the same new name can both pass the lookup; the unique index
     * then refuses the second, which is the same answer as the lookup's. The DAO
     * hands the refusal back wrapped (a LIMSRuntimeException around Hibernate's
     * constraint error), so the index is looked for along the whole cause chain.
     */
    private static boolean refusedByTheNameIndex(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            if (cause.getMessage() != null && cause.getMessage().contains(NAME_INDEX)) {
                return true;
            }
        }
        return false;
    }

    private static void validate(ListRequest body) {
        if (body.name == null || body.name.isBlank()) {
            throw new Refusal("name", "admin.notifications.lists.nameRequired", Map.of());
        }
        refuseLongerThan("name", body.name.trim(), NAME_MAX);
        refuseLongerThan("description", blankToNull(body.description), DESCRIPTION_MAX);
    }

    private static void validate(MemberRequest body) {
        if (body.name == null || body.name.isBlank()) {
            throw new Refusal("name", "admin.notifications.lists.member.nameRequired", Map.of());
        }
        refuseLongerThan("name", body.name.trim(), NAME_MAX);
        String email = blankToNull(body.email);
        String phone = blankToNull(body.phone);
        if (email == null && phone == null) {
            throw new Refusal("address", "admin.notifications.lists.member.needAddress", Map.of());
        }
        if (email != null) {
            refuseLongerThan("email", email, EMAIL_MAX);
            if (!GenericValidator.isEmail(email)) {
                throw new Refusal("email", "admin.notifications.lists.member.emailInvalid", Map.of());
            }
        }
        if (phone != null) {
            refuseLongerThan("phone", phone, PHONE_MAX);
            long digits = phone.chars().filter(Character::isDigit).count();
            if (!PHONE_CHARACTERS.matcher(phone).matches() || digits < PHONE_MIN_DIGITS || digits > PHONE_MAX_DIGITS) {
                throw new Refusal("phone", "admin.notifications.lists.member.phoneInvalid", Map.of());
            }
        }
    }

    private static void refuseLongerThan(String field, String value, int max) {
        if (value != null && value.length() > max) {
            throw new Refusal(field, "admin.notifications.lists.tooLong", Map.of("max", max));
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static void apply(DistributionList list, ListRequest body) {
        list.setName(body.name.trim());
        list.setDescription(blankToNull(body.description));
        list.setMayReceiveIdentifiers(Boolean.TRUE.equals(body.mayReceiveIdentifiers));
    }

    private static void apply(DistributionListMember member, MemberRequest body) {
        member.setName(body.name.trim());
        member.setEmail(blankToNull(body.email));
        member.setPhone(blankToNull(body.phone));
    }
}
