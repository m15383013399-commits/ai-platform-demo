package com.aiplatform.ontology.service;

import com.aiplatform.auth.LoginUser;
import com.aiplatform.auth.UserContext;
import com.aiplatform.common.BizException;
import com.aiplatform.ontology.dto.*;
import com.aiplatform.ontology.entity.Domain;
import com.aiplatform.ontology.entity.OntChange;
import com.aiplatform.ontology.entity.OntInstance;
import com.aiplatform.ontology.entity.ObjectType;
import com.aiplatform.ontology.entity.PropertyDefinition;
import com.aiplatform.ontology.entity.OntologyVersion;
import com.aiplatform.ontology.mapper.DomainMapper;
import com.aiplatform.ontology.mapper.OntChangeMapper;
import com.aiplatform.ontology.mapper.OntInstanceMapper;
import com.aiplatform.ontology.mapper.ObjectTypeMapper;
import com.aiplatform.system.entity.SysRole;
import com.aiplatform.system.mapper.SysRoleMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 本体变更与发布工作流（P1-2 + 数据修复草稿）。
 *
 * 两种变更单（change_type）：
 * - SCHEMA：草稿 schema vs 最新发布版本的差异；提交冻结草稿快照，审批通过按快照发布新版本
 * - DATA_FIX：采纳智能体解读建议生成的数据修复草稿（针对异常实例的命中对象属性），
 *   提交后审批通过直接应用属性修改并重跑审查规则，不产生新版本
 *
 * 生命周期：DRAFT（仅数据修复草稿）→ PENDING → APPROVED / REJECTED / CANCELED；两类审批互不阻塞。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OntologyChangeService {

    private final OntChangeMapper changeMapper;
    private final OntologyVersionService versionService;
    private final OntologyFixService fixService;
    private final DomainMapper domainMapper;
    private final OntInstanceMapper instanceMapper;
    private final ObjectTypeMapper objectTypeMapper;
    private final SysRoleMapper roleMapper;
    private final ObjectMapper objectMapper;

    // ==================== 查询 ====================

    /** 当前草稿 vs 最新已发布版本的差异预览 */
    public ChangePreviewVO preview(Long domainId) {
        Domain d = requireDomain(domainId);
        String beforeJson = versionService.publishedBaseSnapshotJson(domainId);
        String afterJson = versionService.draftSnapshotJson(domainId);
        OntologyVersionService.Snapshot before = versionService.parseSnapshot(beforeJson);
        OntologyVersionService.Snapshot after = versionService.parseSnapshot(afterJson);
        if (before == null || after == null) throw new BizException("版本快照不完整，无法比较变更");
        DiffResult dr = diff(before, after);
        OntologyVersion pub = versionService.published(domainId);

        ChangePreviewVO vo = new ChangePreviewVO();
        vo.setDomainId(domainId);
        vo.setDomainName(d.getName());
        vo.setBaseVersionTag(pub == null ? null : pub.getVersionTag());
        vo.setHasChanges(dr.changed);
        vo.setSummary(dr.summary);
        vo.setTypeAdded(dr.typeAdded);
        vo.setTypeUpdated(dr.typeUpdated);
        vo.setTypeRemoved(dr.typeRemoved);
        vo.setRelAdded(dr.relAdded);
        vo.setRelUpdated(dr.relUpdated);
        vo.setRelRemoved(dr.relRemoved);
        vo.setDiff(dr.diff);
        vo.setNextVersionLabel(versionService.nextVersionLabel(domainId));
        return vo;
    }

    /** 变更申请列表（可按域 / 状态过滤），附带当前用户的 canApprove / canCancel 与 draftChanged */
    public List<OntChangeVO> list(Long domainId, String status) {
        LoginUser cur = UserContext.require();
        String st = StringUtils.hasText(status) ? status.trim().toUpperCase() : null;
        List<OntChange> rows = changeMapper.list(domainId, st, 200);
        Map<String, String> roleNames = roleNameMap();
        Map<Long, String> draftShaCache = new HashMap<>();
        List<OntChangeVO> out = new ArrayList<>();
        for (OntChange c : rows) {
            OntChangeVO vo = baseVO(c, roleNames);
            boolean dataFix = OntChange.TYPE_DATA_FIX.equals(normalizeType(c.getChangeType()));
            if (OntChange.STATUS_PENDING.equals(c.getStatus())) {
                if (dataFix) {
                    vo.setDraftChanged(false);
                } else {
                    String curSha = draftShaCache.computeIfAbsent(c.getDomainId(),
                            did -> versionService.sha256(versionService.draftSnapshotJson(did)));
                    vo.setDraftChanged(c.getSnapshotSha256() != null && !c.getSnapshotSha256().equals(curSha));
                }
                vo.setCanApprove(canApprove(cur, c.getRoleCode()));
                vo.setCanCancel(cur.isAdmin() || Objects.equals(cur.getUserId(), c.getSubmitterId()));
                vo.setCanEdit(false);
                vo.setCanResubmit(false);
            } else if (OntChange.STATUS_DRAFT.equals(c.getStatus())) {
                vo.setDraftChanged(false);
                vo.setCanApprove(false);
                vo.setCanCancel(false);
                vo.setCanEdit(canEditDraft(cur, c));
                vo.setCanResubmit(false);
            } else {
                vo.setDraftChanged(false);
                vo.setCanApprove(false);
                vo.setCanCancel(false);
                vo.setCanEdit(false);
                vo.setCanResubmit(canResubmit(cur, c));
            }
            out.add(vo);
        }
        return out;
    }

    /** 可作为审批角色的启用角色（需具备 ontology:approve 权限） */
    public List<Map<String, Object>> roles() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (SysRole r : roleMapper.listAll()) {
            if (!Integer.valueOf(1).equals(r.getStatus())) continue;
            List<String> permCodes = roleMapper.listPermCodes(r.getId());
            if (permCodes == null || !permCodes.contains("ontology:approve")) continue;
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("code", r.getCode());
            o.put("name", r.getName());
            out.add(o);
        }
        return out;
    }

    // ==================== 提交 / 审批 / 撤回 ====================

    @Transactional
    public OntChangeVO submit(ChangeSubmitReq req) {
        LoginUser cur = UserContext.require();
        if (req == null || req.getDomainId() == null) {
            throw new BizException("domainId 必填");
        }
        Domain d = requireDomain(req.getDomainId());
        if (!StringUtils.hasText(req.getRoleCode())) {
            throw new BizException("请选择审批角色");
        }
        SysRole role = requireApproverRole(req.getRoleCode());
        if (changeMapper.countPending(d.getId()) > 0) {
            throw new BizException("该本体域已有待审批的变更申请，请先等待处理或撤回");
        }

        String beforeJson = versionService.publishedBaseSnapshotJson(d.getId());
        String afterJson = versionService.draftSnapshotJson(d.getId());
        OntologyVersionService.Snapshot before = versionService.parseSnapshot(beforeJson);
        OntologyVersionService.Snapshot after = versionService.parseSnapshot(afterJson);
        if (before == null || after == null) throw new BizException("版本快照不完整，无法提交变更");
        DiffResult dr = diff(before, after);
        if (!dr.changed) {
            throw new BizException("草稿相对当前已发布版本没有变更，无需提交变更申请");
        }

        String label = StringUtils.hasText(req.getVersionLabel())
                ? req.getVersionLabel().trim()
                : versionService.nextVersionLabel(d.getId());
        if (label.length() > 64) {
            throw new BizException("版本标签不能超过 64 个字符");
        }
        String note = req.getChangeNote() == null ? null : req.getChangeNote().trim();
        if (note != null && note.length() > 500) {
            throw new BizException("变更说明不能超过 500 个字符");
        }

        OntChange c = new OntChange();
        c.setDomainId(d.getId());
        c.setChangeType(OntChange.TYPE_SCHEMA);
        c.setVersionLabel(label);
        c.setChangeNote(note);
        c.setRoleCode(role.getCode());
        c.setStatus(OntChange.STATUS_PENDING);
        c.setBeforeJson(beforeJson);
        c.setAfterJson(afterJson);
        c.setDiffJson(writeJson(dr.diff));
        c.setSnapshotSha256(versionService.sha256(afterJson));
        c.setSummary(dr.summary);
        c.setTypeAdded(dr.typeAdded);
        c.setTypeUpdated(dr.typeUpdated);
        c.setTypeRemoved(dr.typeRemoved);
        c.setRelAdded(dr.relAdded);
        c.setRelUpdated(dr.relUpdated);
        c.setRelRemoved(dr.relRemoved);
        c.setSubmitterId(cur.getUserId());
        c.setSubmitterName(displayName(cur));
        changeMapper.insert(c);
        log.info("ontology change #{} submitted: domain={} label={} role={} summary={}",
                c.getId(), d.getId(), label, role.getCode(), dr.summary);

        OntChange saved = changeMapper.get(c.getId());
        saved.setDomainName(d.getName());
        saved.setDomainCode(d.getCode());
        OntChangeVO vo = baseVO(saved, roleNameMap());
        vo.setDraftChanged(false);
        vo.setCanApprove(canApprove(cur, saved.getRoleCode()));
        vo.setCanCancel(true);
        vo.setCanEdit(false);
        return vo;
    }

    @Transactional
    public OntChangeVO decide(Long id, ChangeDecisionReq req) {
        LoginUser cur = UserContext.require();
        String decision = req == null || req.getDecision() == null ? "" : req.getDecision().trim().toUpperCase();
        if (!"APPROVE".equals(decision) && !"REJECT".equals(decision)) {
            throw new BizException("审批决定只能是 APPROVE 或 REJECT");
        }
        OntChange c = changeMapper.get(id);
        if (c == null) {
            throw new BizException("变更申请不存在");
        }
        if (!OntChange.STATUS_PENDING.equals(c.getStatus())) {
            throw new BizException("该变更申请已处理（" + statusLabel(c.getStatus()) + "）");
        }
        if (!cur.hasPerm("ontology:approve")) {
            throw new BizException("没有本体变更审批权限");
        }
        if (!cur.isAdmin() && !userHasRole(cur.getUserId(), c.getRoleCode())) {
            throw new BizException("你的角色无权审批该变更，需要具备「" + roleName(c.getRoleCode()) + "」角色的用户审批");
        }
        String comment = req.getComment() == null ? "" : req.getComment().trim();
        if ("REJECT".equals(decision) && !StringUtils.hasText(comment)) {
            throw new BizException("驳回时请填写审批意见");
        }
        if (comment.length() > 500) {
            throw new BizException("审批意见不能超过 500 个字符");
        }

        // 条件更新认领，避免两个审批人并发重复通过/发布
        String claimStatus = "APPROVE".equals(decision)
                ? OntChange.STATUS_APPROVING : OntChange.STATUS_REJECTED;
        if (changeMapper.claim(id, claimStatus) == 0) {
            throw new BizException("该变更申请已被处理，请刷新后重试");
        }
        c = changeMapper.get(id);
        c.setApproverId(cur.getUserId());
        c.setApproverName(displayName(cur));
        c.setDecisionComment(comment);
        c.setDecidedAt(LocalDateTime.now());
        boolean dataFix = OntChange.TYPE_DATA_FIX.equals(normalizeType(c.getChangeType()));
        if ("APPROVE".equals(decision)) {
            if (dataFix) {
                List<OntFixItem> fixes = parseFixItems(c.getAfterJson());
                int applied = fixService.applyFixes(c.getDomainId(), fixes);
                c.setStatus(OntChange.STATUS_APPROVED);
                c.setVersionId(null);
                c.setVersionTag(null);
                if (!StringUtils.hasText(comment)) {
                    c.setDecisionComment("已应用修复 " + applied + " 项并重跑审查规则");
                }
                log.info("ontology fix change #{} approved, applied {} fix(es)", c.getId(), applied);
            } else {
                String note = StringUtils.hasText(c.getChangeNote())
                        ? c.getChangeNote() : "变更单 #" + c.getId() + " 审批通过";
                OntologyVersion v = versionService.publishSnapshot(
                        c.getDomainId(), c.getVersionLabel(), note, c.getAfterJson(), cur.getUserId());
                c.setStatus(OntChange.STATUS_APPROVED);
                c.setVersionId(v.getId());
                c.setVersionTag(v.getVersionTag());
                log.info("ontology change #{} approved, published version {} ({})", c.getId(), v.getId(), v.getVersionTag());
            }
        } else {
            c.setStatus(OntChange.STATUS_REJECTED);
            log.info("ontology {} #{} rejected by {}", dataFix ? "fix change" : "change", c.getId(), cur.getUsername());
        }
        changeMapper.finish(c);
        return toVOWithEnrich(changeMapper.get(id), cur);
    }

    @Transactional
    public OntChangeVO cancel(Long id) {
        LoginUser cur = UserContext.require();
        OntChange c = changeMapper.get(id);
        if (c == null) {
            throw new BizException("变更申请不存在");
        }
        if (!OntChange.STATUS_PENDING.equals(c.getStatus())) {
            throw new BizException(OntChange.STATUS_DRAFT.equals(c.getStatus())
                    ? "修复草稿尚未提交审批，可直接丢弃草稿"
                    : "该变更申请已处理（" + statusLabel(c.getStatus()) + "），不能撤回");
        }
        if (!cur.isAdmin() && !Objects.equals(cur.getUserId(), c.getSubmitterId())) {
            throw new BizException("只有提交人本人或管理员可以撤回变更申请");
        }
        if (changeMapper.claim(id, OntChange.STATUS_CANCELED) == 0) {
            throw new BizException("该变更申请已被处理，请刷新后重试");
        }
        c = changeMapper.get(id);
        c.setStatus(OntChange.STATUS_CANCELED);
        c.setApproverId(cur.getUserId());
        c.setApproverName(displayName(cur));
        c.setDecisionComment("提交人撤回");
        c.setDecidedAt(LocalDateTime.now());
        changeMapper.finish(c);
        return toVOWithEnrich(changeMapper.get(id), cur);
    }

    // ==================== 数据修复草稿（异常 → 智能体建议 → 变更草稿） ====================

    /**
     * 采纳智能体解读建议：以异常实例为来源生成数据修复草稿。
     * 同一异常已有待审批修复单时拒绝；已有草稿时刷新建议与修复项后复用（幂等）。
     */
    @Transactional
    public OntChangeVO adoptFixDraft(FixAdoptReq req) {
        LoginUser cur = UserContext.require();
        if (req == null || req.getDomainId() == null || req.getAnomalyInstanceId() == null) {
            throw new BizException("domainId / anomalyInstanceId 必填");
        }
        Domain d = requireDomain(req.getDomainId());
        OntInstance anomaly = instanceMapper.get(req.getAnomalyInstanceId());
        if (anomaly == null || !d.getId().equals(anomaly.getDomainId())) {
            throw new BizException("异常实例不存在或不属于该本体域");
        }
        OntChange open = changeMapper.getOpenFix(d.getId(), anomaly.getId());
        if (open != null && OntChange.STATUS_PENDING.equals(open.getStatus())) {
            throw new BizException("该异常已有待审批的修复申请（#" + open.getId() + "），请先处理或撤回");
        }
        List<OntFixItem> fixes = fixService.derive(d.getId(), anomaly.getId());
        String suggestion = req.getSuggestion() == null ? null : req.getSuggestion().trim();
        if (suggestion != null && suggestion.length() > 20000) {
            suggestion = suggestion.substring(0, 20000) + "…";
        }
        String snapshotJson = buildSourceSnapshot(anomaly);
        String fixJson = writeFixPayload(fixes);
        String summary = fixSummary(fixes);
        String agentName = StringUtils.hasText(req.getAgentName()) ? truncate(req.getAgentName().trim(), 64) : null;
        String note = defaultFixNote(anomaly, fixes, agentName);

        long id;
        if (open != null) {
            // 复用已有草稿：刷新修复项与建议，保留已填写的说明与审批角色
            OntChange c = open;
            c.setFixJson(fixJson);
            c.setSummary(summary);
            c.setSourceSnapshotJson(snapshotJson);
            c.setAfterJson("{}");
            if (StringUtils.hasText(suggestion)) c.setSuggestionText(suggestion);
            if (req.getAgentId() != null) c.setAgentId(req.getAgentId());
            if (agentName != null) c.setAgentName(agentName);
            if (req.getConversationId() != null) c.setConversationId(req.getConversationId());
            if (!StringUtils.hasText(c.getChangeNote())) c.setChangeNote(note);
            c.setRoleCode(c.getRoleCode() == null ? "" : c.getRoleCode());
            if (changeMapper.updateFixDraft(c) == 0) {
                throw new BizException("修复草稿状态已变化，请刷新后重试");
            }
            id = c.getId();
        } else {
            OntChange c = new OntChange();
            c.setDomainId(d.getId());
            c.setVersionLabel(null);
            c.setChangeType(OntChange.TYPE_DATA_FIX);
            c.setSourceType(OntChange.SOURCE_ANOMALY);
            c.setSourceInstanceId(anomaly.getId());
            c.setSourceInstanceName(truncate(anomaly.getName(), 128));
            c.setSourceSnapshotJson(snapshotJson);
            c.setFixJson(fixJson);
            c.setSuggestionText(suggestion);
            c.setAgentId(req.getAgentId());
            c.setAgentName(agentName);
            c.setConversationId(req.getConversationId());
            c.setChangeNote(note);
            c.setRoleCode("");
            c.setStatus(OntChange.STATUS_DRAFT);
            c.setBeforeJson(null);
            c.setAfterJson("{}");
            c.setDiffJson(null);
            c.setSnapshotSha256(null);
            c.setSummary(summary);
            c.setTypeAdded(0);
            c.setTypeUpdated(0);
            c.setTypeRemoved(0);
            c.setRelAdded(0);
            c.setRelUpdated(0);
            c.setRelRemoved(0);
            c.setSubmitterId(cur.getUserId());
            c.setSubmitterName(displayName(cur));
            changeMapper.insert(c);
            id = c.getId();
        }
        log.info("ontology fix draft #{} {}: domain={} anomaly={} fixes={}",
                id, open != null ? "refreshed" : "created", d.getId(), anomaly.getId(), fixes.size());
        return toVOWithEnrich(changeMapper.get(id), cur);
    }

    /** 保存修复草稿（仅 DRAFT，创建人或管理员）：可改修复值、变更说明、预选审批角色 */
    @Transactional
    public OntChangeVO updateFixDraft(Long id, FixDraftUpdateReq req) {
        LoginUser cur = UserContext.require();
        OntChange c = requireDraft(id, cur);
        List<OntFixItem> fixes = parseFixItems(c.getFixJson());
        String note = req != null && req.getChangeNote() != null ? req.getChangeNote().trim() : c.getChangeNote();
        if (note != null && note.length() > 500) {
            throw new BizException("变更说明不能超过 500 个字符");
        }
        String roleCode = c.getRoleCode() == null ? "" : c.getRoleCode();
        if (req != null && StringUtils.hasText(req.getRoleCode())) {
            roleCode = requireApproverRole(req.getRoleCode()).getCode();
        }
        if (req != null && req.getFixes() != null) {
            for (FixDraftUpdateReq.FixValue p : req.getFixes()) {
                if (p == null) continue;
                for (OntFixItem f : fixes) {
                    if (Objects.equals(f.getInstanceId(), p.getInstanceId()) && Objects.equals(f.getField(), p.getField())) {
                        if (p.getAfter() != null) f.setAfter(p.getAfter().trim());
                    }
                }
            }
        }
        validateFixItems(fixes);
        c.setChangeNote(note == null ? "" : note);
        c.setRoleCode(roleCode);
        c.setFixJson(writeFixPayload(fixes));
        c.setAfterJson("{}");
        c.setSummary(fixSummary(fixes));
        if (changeMapper.updateFixDraft(c) == 0) {
            throw new BizException("草稿已被处理，请刷新后重试");
        }
        return toVOWithEnrich(changeMapper.get(id), cur);
    }

    /** 提交修复草稿：DRAFT → PENDING，冻结修复内容快照并指定审批角色 */
    @Transactional
    public OntChangeVO submitFixDraft(Long id, ChangeDraftSubmitReq req) {
        LoginUser cur = UserContext.require();
        OntChange c = requireDraft(id, cur);
        String roleCode = req != null && StringUtils.hasText(req.getRoleCode())
                ? req.getRoleCode().trim() : c.getRoleCode();
        if (!StringUtils.hasText(roleCode)) {
            throw new BizException("请选择审批角色");
        }
        SysRole role = requireApproverRole(roleCode);
        String note = req != null && req.getChangeNote() != null ? req.getChangeNote().trim() : c.getChangeNote();
        if (note != null && note.length() > 500) {
            throw new BizException("变更说明不能超过 500 个字符");
        }
        List<OntFixItem> fixes = parseFixItems(c.getFixJson());
        validateFixItems(fixes);
        String frozen = writeFixPayload(fixes);
        c.setRoleCode(role.getCode());
        c.setChangeNote(note == null ? "" : note);
        c.setFixJson(frozen);
        c.setAfterJson(frozen);
        c.setSnapshotSha256(versionService.sha256(frozen));
        c.setSummary(fixSummary(fixes));
        if (changeMapper.submitFixDraft(c) == 0) {
            throw new BizException("草稿状态已变化，请刷新后重试");
        }
        log.info("ontology fix change #{} submitted: domain={} anomaly={} role={} fixes={}",
                id, c.getDomainId(), c.getSourceInstanceId(), role.getCode(), fixes.size());
        return toVOWithEnrich(changeMapper.get(id), cur);
    }

    /**
     * 一键重提被驳回 / 撤回的修复单：基于原单冻结的修复内容克隆新单并直接提交审批。
     * 当前值会刷新（避免展示过期 before）；若修复值已等于当前值则拒绝，提示重新采纳。
     */
    @Transactional
    public OntChangeVO resubmitFix(Long id) {
        LoginUser cur = UserContext.require();
        OntChange old = changeMapper.get(id);
        if (old == null) {
            throw new BizException("变更申请不存在");
        }
        if (!OntChange.TYPE_DATA_FIX.equals(normalizeType(old.getChangeType()))) {
            throw new BizException("只有数据修复单支持一键重提");
        }
        if (!OntChange.STATUS_REJECTED.equals(old.getStatus())
                && !OntChange.STATUS_CANCELED.equals(old.getStatus())) {
            throw new BizException("只有已驳回 / 已撤回的修复单可以一键重提（当前：" + statusLabel(old.getStatus()) + "）");
        }
        if (!cur.isAdmin() && !Objects.equals(cur.getUserId(), old.getSubmitterId())) {
            throw new BizException("只有原提交人或管理员可以一键重提");
        }
        if (!StringUtils.hasText(old.getRoleCode())) {
            throw new BizException("原修复单未指定审批角色，请重新采纳并在草稿中指定角色后提交");
        }
        SysRole role = requireApproverRole(old.getRoleCode());
        OntInstance anomaly = old.getSourceInstanceId() == null ? null : instanceMapper.get(old.getSourceInstanceId());
        if (anomaly == null || !old.getDomainId().equals(anomaly.getDomainId())) {
            throw new BizException("来源异常已不存在，请重新解读该异常后再采纳");
        }
        if (changeMapper.getOpenFix(old.getDomainId(), anomaly.getId()) != null) {
            throw new BizException("该异常已有新的修复草稿或待审批单，请先处理后再重提");
        }

        List<OntFixItem> fixes = parseFixItems(old.getAfterJson());
        if (fixes.isEmpty()) fixes = parseFixItems(old.getFixJson());
        validateFixItems(fixes);
        for (OntFixItem f : fixes) {
            OntInstance inst = instanceMapper.get(f.getInstanceId());
            if (inst == null || !old.getDomainId().equals(inst.getDomainId())) {
                throw new BizException("修复目标实例已不存在（实例 #" + f.getInstanceId() + "），请重新采纳生成");
            }
            ObjectType t = objectTypeMapper.get(inst.getObjectTypeId());
            Object cv = parseMap(inst.getPropsJson()).get(f.getField());
            String current = cv == null ? "" : String.valueOf(cv).trim();
            if (Objects.equals(f.getAfter(), current)) {
                throw new BizException("修复值「" + f.getAfter() + "」已等于「" + inst.getName() + "」当前值，请重新采纳生成修复建议");
            }
            f.setBefore(current);
            f.setInstanceName(inst.getName());
            f.setTypeName(t == null ? f.getTypeName() : t.getName());
        }

        String frozen = writeFixPayload(fixes);
        OntChange c = new OntChange();
        c.setDomainId(old.getDomainId());
        c.setChangeType(OntChange.TYPE_DATA_FIX);
        c.setSourceType(old.getSourceType());
        c.setSourceInstanceId(anomaly.getId());
        c.setSourceInstanceName(truncate(anomaly.getName(), 128));
        c.setSourceSnapshotJson(buildSourceSnapshot(anomaly));
        c.setFixJson(frozen);
        c.setAfterJson(frozen);
        c.setSuggestionText(old.getSuggestionText());
        c.setAgentId(old.getAgentId());
        c.setAgentName(old.getAgentName());
        c.setConversationId(old.getConversationId());
        String note = StringUtils.hasText(old.getChangeNote())
                ? old.getChangeNote() : ("一键重提修复单 #" + old.getId());
        c.setChangeNote(truncate(note, 500));
        c.setRoleCode(role.getCode());
        c.setStatus(OntChange.STATUS_PENDING);
        c.setBeforeJson(null);
        c.setDiffJson(null);
        c.setSnapshotSha256(versionService.sha256(frozen));
        c.setSummary(fixSummary(fixes));
        c.setTypeAdded(0);
        c.setTypeUpdated(0);
        c.setTypeRemoved(0);
        c.setRelAdded(0);
        c.setRelUpdated(0);
        c.setRelRemoved(0);
        c.setSubmitterId(cur.getUserId());
        c.setSubmitterName(displayName(cur));
        changeMapper.insert(c);
        log.info("ontology fix change #{} resubmitted from #{}: role={} fixes={}",
                c.getId(), old.getId(), role.getCode(), fixes.size());
        return toVOWithEnrich(changeMapper.get(c.getId()), cur);
    }

    /** 丢弃修复草稿（仅 DRAFT，创建人或管理员） */
    @Transactional
    public void discardDraft(Long id) {
        LoginUser cur = UserContext.require();
        requireDraft(id, cur);
        if (changeMapper.deleteDraft(id) == 0) {
            throw new BizException("草稿已被处理，请刷新后重试");
        }
        log.info("ontology fix draft #{} discarded by {}", id, cur.getUsername());
    }

    // ==================== 差异计算 ====================

    private DiffResult diff(OntologyVersionService.Snapshot before, OntologyVersionService.Snapshot after) {
        Map<String, OntologyVersionService.SnapType> bt = new LinkedHashMap<>();
        Map<String, OntologyVersionService.SnapType> at = new LinkedHashMap<>();
        for (OntologyVersionService.SnapType t : before.types) bt.put(t.getCode(), t);
        for (OntologyVersionService.SnapType t : after.types) at.put(t.getCode(), t);
        Map<String, OntologyVersionService.SnapRel> br = new LinkedHashMap<>();
        Map<String, OntologyVersionService.SnapRel> ar = new LinkedHashMap<>();
        for (OntologyVersionService.SnapRel r : before.relations) br.put(r.getCode(), r);
        for (OntologyVersionService.SnapRel r : after.relations) ar.put(r.getCode(), r);

        List<Map<String, Object>> typeAdded = new ArrayList<>();
        List<Map<String, Object>> typeUpdated = new ArrayList<>();
        List<Map<String, Object>> typeRemoved = new ArrayList<>();
        for (OntologyVersionService.SnapType a : after.types) {
            OntologyVersionService.SnapType b = bt.get(a.getCode());
            if (b == null) {
                Map<String, Object> it = new LinkedHashMap<>();
                it.put("code", a.getCode());
                it.put("name", a.getName());
                it.put("color", a.getColor());
                it.put("description", a.getDescription());
                it.put("changes", propertyDiff(List.of(), a.properties));
                typeAdded.add(it);
            } else {
                List<Map<String, Object>> changes = new ArrayList<>();
                addChange(changes, "名称", b.getName(), a.getName());
                addChange(changes, "颜色", b.getColor(), a.getColor());
                addChange(changes, "描述", b.getDescription(), a.getDescription());
                changes.addAll(propertyDiff(b.properties, a.properties));
                if (!changes.isEmpty()) {
                    Map<String, Object> it = new LinkedHashMap<>();
                    it.put("code", a.getCode());
                    it.put("name", a.getName());
                    it.put("changes", changes);
                    typeUpdated.add(it);
                }
            }
        }
        for (OntologyVersionService.SnapType b : before.types) {
            if (!at.containsKey(b.getCode())) {
                Map<String, Object> it = new LinkedHashMap<>();
                it.put("code", b.getCode());
                it.put("name", b.getName());
                it.put("changes", propertyDiff(b.properties, List.of()));
                typeRemoved.add(it);
            }
        }

        List<Map<String, Object>> relAdded = new ArrayList<>();
        List<Map<String, Object>> relUpdated = new ArrayList<>();
        List<Map<String, Object>> relRemoved = new ArrayList<>();
        for (OntologyVersionService.SnapRel a : after.relations) {
            OntologyVersionService.SnapRel b = br.get(a.getCode());
            if (b == null) {
                Map<String, Object> it = new LinkedHashMap<>();
                it.put("code", a.getCode());
                it.put("name", a.getName());
                it.put("srcCode", a.getSrcCode());
                it.put("srcName", typeName(at, a.getSrcCode()));
                it.put("dstCode", a.getDstCode());
                it.put("dstName", typeName(at, a.getDstCode()));
                it.put("description", a.getDescription());
                relAdded.add(it);
            } else {
                List<Map<String, Object>> changes = new ArrayList<>();
                addChange(changes, "名称", b.getName(), a.getName());
                if (!Objects.equals(nz(b.getSrcCode()), nz(a.getSrcCode()))) {
                    addChange(changes, "源类型",
                            typeName(bt, b.getSrcCode()) + "（" + b.getSrcCode() + "）",
                            typeName(at, a.getSrcCode()) + "（" + a.getSrcCode() + "）");
                }
                if (!Objects.equals(nz(b.getDstCode()), nz(a.getDstCode()))) {
                    addChange(changes, "目标类型",
                            typeName(bt, b.getDstCode()) + "（" + b.getDstCode() + "）",
                            typeName(at, a.getDstCode()) + "（" + a.getDstCode() + "）");
                }
                addChange(changes, "描述", b.getDescription(), a.getDescription());
                if (!changes.isEmpty()) {
                    Map<String, Object> it = new LinkedHashMap<>();
                    it.put("code", a.getCode());
                    it.put("name", a.getName());
                    it.put("srcName", typeName(at, a.getSrcCode()));
                    it.put("dstName", typeName(at, a.getDstCode()));
                    it.put("changes", changes);
                    relUpdated.add(it);
                }
            }
        }
        for (OntologyVersionService.SnapRel b : before.relations) {
            if (!ar.containsKey(b.getCode())) {
                Map<String, Object> it = new LinkedHashMap<>();
                it.put("code", b.getCode());
                it.put("name", b.getName());
                it.put("srcName", typeName(bt, b.getSrcCode()));
                it.put("dstName", typeName(bt, b.getDstCode()));
                relRemoved.add(it);
            }
        }

        DiffResult dr = new DiffResult();
        dr.typeAdded = typeAdded.size();
        dr.typeUpdated = typeUpdated.size();
        dr.typeRemoved = typeRemoved.size();
        dr.relAdded = relAdded.size();
        dr.relUpdated = relUpdated.size();
        dr.relRemoved = relRemoved.size();
        dr.changed = dr.typeAdded + dr.typeUpdated + dr.typeRemoved + dr.relAdded + dr.relUpdated + dr.relRemoved > 0;

        Map<String, Object> types = new LinkedHashMap<>();
        types.put("added", typeAdded);
        types.put("updated", typeUpdated);
        types.put("removed", typeRemoved);
        Map<String, Object> rels = new LinkedHashMap<>();
        rels.put("added", relAdded);
        rels.put("updated", relUpdated);
        rels.put("removed", relRemoved);
        Map<String, Object> diff = new LinkedHashMap<>();
        diff.put("types", types);
        diff.put("relations", rels);
        dr.diff = diff;
        dr.summary = buildSummary(dr);
        return dr;
    }

    static List<Map<String, Object>> propertyDiff(List<PropertyDefinition> before, List<PropertyDefinition> after) {
        Map<String, PropertyDefinition> remaining = new LinkedHashMap<>();
        for (PropertyDefinition p : before) remaining.put(p.code(), p);
        List<Map<String, Object>> changes = new ArrayList<>();
        for (PropertyDefinition p : after) {
            PropertyDefinition old = remaining.remove(p.code());
            if (Objects.equals(old, p)) continue;
            addChange(changes, "属性 " + p.code(), propertyLabel(old), propertyLabel(p));
        }
        for (PropertyDefinition p : remaining.values()) addChange(changes, "属性 " + p.code(), propertyLabel(p), null);
        return changes;
    }

    private static String propertyLabel(PropertyDefinition p) {
        if (p == null) return null;
        String type = switch (p.dataType()) {
            case "TEXT" -> "文本";
            case "INTEGER" -> "整数";
            case "DECIMAL" -> "小数";
            case "DATE" -> "日期";
            case "DATETIME" -> "日期时间";
            case "BOOLEAN" -> "是非";
            default -> p.dataType();
        };
        return p.name() + " · " + type + (StringUtils.hasText(p.unit()) ? "（" + p.unit() + "）" : "")
                + (p.derived() ? " · 派生" : " · 原生") + (p.required() ? " · 必填" : " · 选填")
                + (p.identity() ? " · 身份标识" : "") + (StringUtils.hasText(p.description()) ? " · " + p.description() : "");
    }

    private static void addChange(List<Map<String, Object>> list, String field, String before, String after) {
        if (Objects.equals(nz(before), nz(after))) return;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("field", field);
        m.put("before", StringUtils.hasText(before) ? before : "—");
        m.put("after", StringUtils.hasText(after) ? after : "—");
        list.add(m);
    }

    private static String typeName(Map<String, OntologyVersionService.SnapType> map, String code) {
        OntologyVersionService.SnapType t = map.get(code);
        return t == null ? String.valueOf(code) : t.getName();
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static String buildSummary(DiffResult dr) {
        List<String> parts = new ArrayList<>();
        if (dr.typeAdded > 0) parts.add("新增对象类型 " + dr.typeAdded);
        if (dr.typeUpdated > 0) parts.add("修改对象类型 " + dr.typeUpdated);
        if (dr.typeRemoved > 0) parts.add("删除对象类型 " + dr.typeRemoved);
        if (dr.relAdded > 0) parts.add("新增关系类型 " + dr.relAdded);
        if (dr.relUpdated > 0) parts.add("修改关系类型 " + dr.relUpdated);
        if (dr.relRemoved > 0) parts.add("删除关系类型 " + dr.relRemoved);
        return parts.isEmpty() ? "无变更" : String.join("；", parts);
    }

    // ==================== 辅助 ====================

    private Domain requireDomain(Long domainId) {
        Domain d = domainMapper.get(domainId);
        if (d == null) {
            throw new BizException("本体域不存在");
        }
        return d;
    }

    private OntChangeVO toVOWithEnrich(OntChange c, LoginUser cur) {
        Domain d = domainMapper.get(c.getDomainId());
        if (d != null) {
            c.setDomainName(d.getName());
            c.setDomainCode(d.getCode());
        }
        OntChangeVO vo = baseVO(c, roleNameMap());
        boolean dataFix = OntChange.TYPE_DATA_FIX.equals(normalizeType(c.getChangeType()));
        if (OntChange.STATUS_PENDING.equals(c.getStatus())) {
            if (dataFix) {
                vo.setDraftChanged(false);
            } else {
                String curSha = versionService.sha256(versionService.draftSnapshotJson(c.getDomainId()));
                vo.setDraftChanged(c.getSnapshotSha256() != null && !c.getSnapshotSha256().equals(curSha));
            }
            vo.setCanApprove(canApprove(cur, c.getRoleCode()));
            vo.setCanCancel(cur.isAdmin() || Objects.equals(cur.getUserId(), c.getSubmitterId()));
            vo.setCanEdit(false);
            vo.setCanResubmit(false);
        } else if (OntChange.STATUS_DRAFT.equals(c.getStatus())) {
            vo.setDraftChanged(false);
            vo.setCanApprove(false);
            vo.setCanCancel(false);
            vo.setCanEdit(canEditDraft(cur, c));
            vo.setCanResubmit(false);
        } else {
            vo.setDraftChanged(false);
            vo.setCanApprove(false);
            vo.setCanCancel(false);
            vo.setCanEdit(false);
            vo.setCanResubmit(canResubmit(cur, c));
        }
        return vo;
    }

    private OntChangeVO baseVO(OntChange c, Map<String, String> roleNames) {
        OntChangeVO vo = new OntChangeVO();
        vo.setId(c.getId());
        vo.setDomainId(c.getDomainId());
        vo.setDomainName(c.getDomainName());
        vo.setDomainCode(c.getDomainCode());
        vo.setChangeType(normalizeType(c.getChangeType()));
        vo.setVersionLabel(c.getVersionLabel());
        vo.setChangeNote(c.getChangeNote());
        vo.setRoleCode(c.getRoleCode());
        vo.setRoleName(roleNames.getOrDefault(c.getRoleCode(), c.getRoleCode()));
        vo.setStatus(c.getStatus());
        vo.setSummary(c.getSummary());
        vo.setTypeAdded(nvl(c.getTypeAdded()));
        vo.setTypeUpdated(nvl(c.getTypeUpdated()));
        vo.setTypeRemoved(nvl(c.getTypeRemoved()));
        vo.setRelAdded(nvl(c.getRelAdded()));
        vo.setRelUpdated(nvl(c.getRelUpdated()));
        vo.setRelRemoved(nvl(c.getRelRemoved()));
        vo.setSubmitterId(c.getSubmitterId());
        vo.setSubmitterName(c.getSubmitterName());
        vo.setApproverId(c.getApproverId());
        vo.setApproverName(c.getApproverName());
        vo.setDecisionComment(c.getDecisionComment());
        vo.setDecidedAt(c.getDecidedAt());
        vo.setVersionId(c.getVersionId());
        vo.setVersionTag(c.getVersionTag());
        vo.setCreatedAt(c.getCreatedAt());
        vo.setDiff(parseMap(c.getDiffJson()));
        // 数据修复单字段
        vo.setSourceType(c.getSourceType());
        vo.setSourceInstanceId(c.getSourceInstanceId());
        vo.setSourceInstanceName(c.getSourceInstanceName());
        Map<String, Object> snap = parseMap(c.getSourceSnapshotJson());
        vo.setSourceSnapshot(snap.isEmpty() ? null : snap);
        vo.setFixes(parseFixMaps(c.getFixJson()));
        vo.setSuggestionText(c.getSuggestionText());
        vo.setAgentId(c.getAgentId());
        vo.setAgentName(c.getAgentName());
        vo.setConversationId(c.getConversationId());
        return vo;
    }

    // ---- 数据修复草稿辅助 ----

    private OntChange requireDraft(Long id, LoginUser cur) {
        OntChange c = changeMapper.get(id);
        if (c == null) {
            throw new BizException("变更申请不存在");
        }
        if (!OntChange.TYPE_DATA_FIX.equals(normalizeType(c.getChangeType()))) {
            throw new BizException("该变更单不是数据修复单，不支持按草稿编辑");
        }
        if (!OntChange.STATUS_DRAFT.equals(c.getStatus())) {
            throw new BizException("只有草稿状态的修复单可以编辑（当前：" + statusLabel(c.getStatus()) + "）");
        }
        if (!cur.isAdmin() && !Objects.equals(cur.getUserId(), c.getSubmitterId())) {
            throw new BizException("只有草稿创建人或管理员可以操作该修复草稿");
        }
        return c;
    }

    private boolean canEditDraft(LoginUser cur, OntChange c) {
        return cur.hasPerm("ontology:edit") && (cur.isAdmin() || Objects.equals(cur.getUserId(), c.getSubmitterId()));
    }

    /** 已驳回 / 已撤回的数据修复单：创建人或管理员、且同异常暂无未结束修复单时可一键重提 */
    private boolean canResubmit(LoginUser cur, OntChange c) {
        if (!OntChange.TYPE_DATA_FIX.equals(normalizeType(c.getChangeType()))) return false;
        if (!OntChange.STATUS_REJECTED.equals(c.getStatus())
                && !OntChange.STATUS_CANCELED.equals(c.getStatus())) return false;
        if (!cur.hasPerm("ontology:edit")) return false;
        if (!cur.isAdmin() && !Objects.equals(cur.getUserId(), c.getSubmitterId())) return false;
        if (!StringUtils.hasText(c.getRoleCode()) || c.getSourceInstanceId() == null) return false;
        return changeMapper.getOpenFix(c.getDomainId(), c.getSourceInstanceId()) == null;
    }

    private SysRole requireApproverRole(String roleCode) {
        SysRole role = roleMapper.getByCode(roleCode.trim().toUpperCase());
        if (role == null || !Integer.valueOf(1).equals(role.getStatus())) {
            throw new BizException("审批角色不存在或已停用");
        }
        List<String> rolePerms = roleMapper.listPermCodes(role.getId());
        if (rolePerms == null || !rolePerms.contains("ontology:approve")) {
            throw new BizException("角色「" + role.getName() + "」没有本体变更审批权限，不能作为审批角色");
        }
        return role;
    }

    private static String normalizeType(String changeType) {
        return OntChange.TYPE_DATA_FIX.equalsIgnoreCase(changeType == null ? "" : changeType)
                ? OntChange.TYPE_DATA_FIX : OntChange.TYPE_SCHEMA;
    }

    /** 来源异常快照：{ id, name, typeId, typeCode, typeName, props } */
    private String buildSourceSnapshot(OntInstance anomaly) {
        ObjectType t = objectTypeMapper.get(anomaly.getObjectTypeId());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", anomaly.getId());
        m.put("name", anomaly.getName());
        m.put("typeId", anomaly.getObjectTypeId());
        m.put("typeCode", t == null ? null : t.getCode());
        m.put("typeName", t == null ? null : t.getName());
        m.put("props", parseMap(anomaly.getPropsJson()));
        return writeJson(m);
    }

    private List<OntFixItem> parseFixItems(String fixJson) {
        List<OntFixItem> out = new ArrayList<>();
        if (!StringUtils.hasText(fixJson)) return out;
        try {
            Map<?, ?> m = objectMapper.readValue(fixJson, LinkedHashMap.class);
            Object arr = m.get("fixes");
            if (arr instanceof List<?> list) {
                for (Object o : list) {
                    out.add(objectMapper.convertValue(o, OntFixItem.class));
                }
            }
        } catch (Exception e) {
            log.warn("parse fix_json failed: {}", e.getMessage());
        }
        return out;
    }

    private List<Map<String, Object>> parseFixMaps(String fixJson) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (OntFixItem f : parseFixItems(fixJson)) {
            out.add(objectMapper.convertValue(f, LinkedHashMap.class));
        }
        return out;
    }

    private String writeFixPayload(List<OntFixItem> fixes) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("fixes", fixes);
        return writeJson(m);
    }

    private void validateFixItems(List<OntFixItem> fixes) {
        if (fixes == null || fixes.isEmpty()) {
            throw new BizException("修复草稿缺少修复项，请重新采纳生成");
        }
        for (OntFixItem f : fixes) {
            String label = (f.getInstanceName() == null ? "实例" : f.getInstanceName()) + "." + f.getField();
            if (f.getInstanceId() == null || !StringUtils.hasText(f.getField())) {
                throw new BizException("修复项不完整（缺少目标实例或字段）");
            }
            String after = f.getAfter() == null ? "" : f.getAfter().trim();
            if (!StringUtils.hasText(after)) {
                throw new BizException("修复值不能为空（" + label + "）");
            }
            if (after.length() > 128) {
                throw new BizException("修复值不能超过 128 个字符（" + label + "）");
            }
            if (Objects.equals(after, f.getBefore() == null ? null : f.getBefore().trim())) {
                throw new BizException("修复值不能与原值相同（" + label + " 当前为 " + f.getBefore() + "）");
            }
            f.setAfter(after);
        }
    }

    /** 摘要：如「数据修复：预付款条款（设备采购合同）·预付款比例(%) 40 → 30」 */
    private static String fixSummary(List<OntFixItem> fixes) {
        if (fixes == null || fixes.isEmpty()) return "数据修复";
        StringBuilder sb = new StringBuilder("数据修复：");
        for (int i = 0; i < fixes.size(); i++) {
            OntFixItem f = fixes.get(i);
            if (i > 0) sb.append("；");
            sb.append(f.getInstanceName()).append("·").append(f.getField())
                    .append(" ").append(f.getBefore()).append(" → ").append(f.getAfter());
        }
        return truncate(sb.toString(), 500);
    }

    private static String defaultFixNote(OntInstance anomaly, List<OntFixItem> fixes, String agentName) {
        StringBuilder sb = new StringBuilder();
        sb.append("采纳智能体「").append(StringUtils.hasText(agentName) ? agentName : "解读助手")
                .append("」的解读建议，修复异常「").append(anomaly.getName()).append("」：");
        for (int i = 0; i < fixes.size(); i++) {
            OntFixItem f = fixes.get(i);
            if (i > 0) sb.append("；");
            sb.append("将「").append(f.getInstanceName()).append("」的「").append(f.getField())
                    .append("」由 ").append(f.getBefore()).append(" 调整为 ").append(f.getAfter());
        }
        sb.append("。");
        return truncate(sb.toString(), 500);
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }

    private Map<String, String> roleNameMap() {
        Map<String, String> m = new HashMap<>();
        for (SysRole r : roleMapper.listAll()) {
            m.put(r.getCode(), r.getName());
        }
        return m;
    }

    private String roleName(String code) {
        SysRole r = roleMapper.getByCode(code);
        return r == null ? code : r.getName();
    }

    private boolean canApprove(LoginUser cur, String roleCode) {
        return cur.hasPerm("ontology:approve") && (cur.isAdmin() || userHasRole(cur.getUserId(), roleCode));
    }

    private boolean userHasRole(Long userId, String roleCode) {
        if (roleCode == null) return false;
        for (SysRole r : roleMapper.listByUserId(userId)) {
            if (Integer.valueOf(1).equals(r.getStatus()) && roleCode.equalsIgnoreCase(r.getCode())) {
                return true;
            }
        }
        return false;
    }

    private String displayName(LoginUser cur) {
        return StringUtils.hasText(cur.getRealName()) ? cur.getRealName() : cur.getUsername();
    }

    private static int nvl(Integer i) {
        return i == null ? 0 : i;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseMap(String json) {
        if (!StringUtils.hasText(json)) {
            return new LinkedHashMap<>();
        }
        try {
            return objectMapper.readValue(json, LinkedHashMap.class);
        } catch (Exception e) {
            log.warn("parse ontology change diff failed: {}", e.getMessage());
            return new LinkedHashMap<>();
        }
    }

    private String writeJson(Object o) {
        try {
            return objectMapper.writeValueAsString(o);
        } catch (Exception e) {
            throw new BizException("生成变更差异失败");
        }
    }

    private static String statusLabel(String status) {
        if (status == null) return "未知";
        switch (status) {
            case OntChange.STATUS_DRAFT: return "草稿";
            case OntChange.STATUS_PENDING: return "待审批";
            case OntChange.STATUS_APPROVING: return "审批中";
            case OntChange.STATUS_APPROVED: return "已通过";
            case OntChange.STATUS_REJECTED: return "已驳回";
            case OntChange.STATUS_CANCELED: return "已撤回";
            default: return status;
        }
    }

    private static class DiffResult {
        boolean changed;
        String summary;
        int typeAdded;
        int typeUpdated;
        int typeRemoved;
        int relAdded;
        int relUpdated;
        int relRemoved;
        Map<String, Object> diff;
    }
}
