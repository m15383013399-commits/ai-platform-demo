package com.aiplatform.ontology.controller;

import com.aiplatform.auth.RequirePerm;
import com.aiplatform.common.ApiResponse;
import com.aiplatform.common.BizException;
import com.aiplatform.ontology.dto.ChangeDecisionReq;
import com.aiplatform.ontology.dto.ChangeDraftSubmitReq;
import com.aiplatform.ontology.dto.ChangePreviewVO;
import com.aiplatform.ontology.dto.ChangeSubmitReq;
import com.aiplatform.ontology.dto.EdgeReq;
import com.aiplatform.ontology.dto.FixAdoptReq;
import com.aiplatform.ontology.dto.FixDraftUpdateReq;
import com.aiplatform.ontology.dto.GraphVO;
import com.aiplatform.ontology.dto.InstanceReq;
import com.aiplatform.ontology.dto.OntChangeVO;
import com.aiplatform.ontology.dto.PublishVersionReq;
import com.aiplatform.ontology.entity.*;
import com.aiplatform.ontology.service.OntologyChangeService;
import com.aiplatform.ontology.service.OntologyService;
import com.aiplatform.ontology.service.OntologyVersionService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/ontology")
@RequiredArgsConstructor
@RequirePerm("ontology:view")
public class OntologyController {

    private final OntologyService service;
    private final OntologyVersionService versionService;
    private final OntologyChangeService changeService;

    // ---------- 域 ----------

    @GetMapping("/domains")
    public ApiResponse<List<Domain>> listDomains() {
        return ApiResponse.ok(service.listDomains());
    }

    @RequirePerm("ontology:edit")
    @PostMapping("/domains")
    public ApiResponse<Domain> createDomain(@RequestBody Domain d) {
        return ApiResponse.ok(service.createDomain(d));
    }

    @RequirePerm("ontology:edit")
    @PutMapping("/domains/{id}")
    public ApiResponse<Void> updateDomain(@PathVariable Long id, @RequestBody Domain d) {
        service.updateDomain(id, d);
        return ApiResponse.ok();
    }

    @RequirePerm("ontology:edit")
    @DeleteMapping("/domains/{id}")
    public ApiResponse<Void> deleteDomain(@PathVariable Long id) {
        service.deleteDomain(id);
        return ApiResponse.ok();
    }

    // ---------- 本体版本 ----------

    /** 某域的版本列表（含发布 / 草稿 / 归档） */
    @GetMapping("/versions")
    public ApiResponse<List<OntologyVersion>> listVersions(@RequestParam Long domainId) {
        return ApiResponse.ok(versionService.list(domainId));
    }

    /** 版本详情（含快照 JSON） */
    @GetMapping("/versions/{id}")
    public ApiResponse<OntologyVersion> versionDetail(@PathVariable Long id) {
        return ApiResponse.ok(versionService.detail(id));
    }

    /** 发布当前草稿为新版本 */
    @RequirePerm("ontology:edit")
    @PostMapping("/versions/publish")
    public ApiResponse<OntologyVersion> publish(@RequestBody PublishVersionReq req) {
        Long userId = com.aiplatform.auth.UserContext.require().getUserId();
        return ApiResponse.ok(versionService.publish(req.getDomainId(), req.getVersionLabel(),
                req.getChangeNote(), userId));
    }

    /** 回滚：把指定版本的 schema 覆盖回草稿 */
    @RequirePerm("ontology:edit")
    @PostMapping("/versions/{id}/rollback")
    public ApiResponse<OntologyVersion> rollback(@PathVariable Long id) {
        Long userId = com.aiplatform.auth.UserContext.require().getUserId();
        return ApiResponse.ok(service.rollback(id, userId));
    }

    /** 归档已发布版本 */
    @RequirePerm("ontology:edit")
    @PostMapping("/versions/{id}/archive")
    public ApiResponse<OntologyVersion> archive(@PathVariable Long id) {
        return ApiResponse.ok(versionService.archive(id));
    }

    // ---------- 变更与发布工作流 ----------

    /** 当前草稿相对最新已发布版本的差异预览（不落库） */
    @GetMapping("/changes/preview")
    public ApiResponse<ChangePreviewVO> changePreview(@RequestParam Long domainId) {
        return ApiResponse.ok(changeService.preview(domainId));
    }

    /** 变更申请列表（可按域 / 状态过滤；带当前用户的 canApprove / canCancel） */
    @GetMapping("/changes")
    public ApiResponse<List<OntChangeVO>> listChanges(@RequestParam(required = false) Long domainId,
                                                      @RequestParam(required = false) String status) {
        return ApiResponse.ok(changeService.list(domainId, status));
    }

    /** 可作为审批角色的启用角色（具备 ontology:approve 权限） */
    @GetMapping("/changes/roles")
    public ApiResponse<List<java.util.Map<String, Object>>> changeRoles() {
        return ApiResponse.ok(changeService.roles());
    }

    /** 提交变更申请（进入待审批） */
    @RequirePerm("ontology:edit")
    @PostMapping("/changes")
    public ApiResponse<OntChangeVO> submitChange(@RequestBody ChangeSubmitReq req) {
        return ApiResponse.ok(changeService.submit(req));
    }

    /** 审批通过 / 驳回 */
    @RequirePerm("ontology:approve")
    @PostMapping("/changes/{id}/decide")
    public ApiResponse<OntChangeVO> decideChange(@PathVariable Long id, @RequestBody ChangeDecisionReq req) {
        return ApiResponse.ok(changeService.decide(id, req));
    }

    /** 撤回待审批的变更申请（提交人或管理员） */
    @RequirePerm("ontology:edit")
    @PostMapping("/changes/{id}/cancel")
    public ApiResponse<OntChangeVO> cancelChange(@PathVariable Long id) {
        return ApiResponse.ok(changeService.cancel(id));
    }

    // ---------- 数据修复草稿（异常 → 采纳智能体建议 → 变更草稿） ----------

    /** 采纳智能体解读建议：生成/刷新数据修复草稿（不提交，仅创建草稿） */
    @RequirePerm("ontology:edit")
    @PostMapping("/changes/fix-draft")
    public ApiResponse<OntChangeVO> adoptFixDraft(@RequestBody FixAdoptReq req) {
        return ApiResponse.ok(changeService.adoptFixDraft(req));
    }

    /** 保存修复草稿（修复值 / 变更说明 / 审批角色） */
    @RequirePerm("ontology:edit")
    @PutMapping("/changes/{id}/draft")
    public ApiResponse<OntChangeVO> updateFixDraft(@PathVariable Long id, @RequestBody FixDraftUpdateReq req) {
        return ApiResponse.ok(changeService.updateFixDraft(id, req));
    }

    /** 提交修复草稿进入待审批（DRAFT → PENDING） */
    @RequirePerm("ontology:edit")
    @PostMapping("/changes/{id}/submit")
    public ApiResponse<OntChangeVO> submitFixDraft(@PathVariable Long id, @RequestBody ChangeDraftSubmitReq req) {
        return ApiResponse.ok(changeService.submitFixDraft(id, req));
    }

    /** 丢弃修复草稿（仅 DRAFT） */
    @RequirePerm("ontology:edit")
    @DeleteMapping("/changes/{id}")
    public ApiResponse<Void> discardFixDraft(@PathVariable Long id) {
        changeService.discardDraft(id);
        return ApiResponse.ok(null);
    }

    /** 一键重提已驳回 / 已撤回的修复单：克隆冻结修复内容并直接进入待审批 */
    @RequirePerm("ontology:edit")
    @PostMapping("/changes/{id}/resubmit")
    public ApiResponse<OntChangeVO> resubmitFixDraft(@PathVariable Long id) {
        return ApiResponse.ok(changeService.resubmitFix(id));
    }

    // ---------- 对象类型 ----------

    @GetMapping("/object-types")
    public ApiResponse<List<ObjectType>> listObjectTypes(@RequestParam Long domainId,
                                                          @RequestParam(required = false) Long versionId) {
        return ApiResponse.ok(service.listObjectTypes(domainId, versionId));
    }

    @RequirePerm("ontology:edit")
    @PostMapping("/object-types")
    public ApiResponse<ObjectType> createObjectType(@RequestBody ObjectType t) {
        return ApiResponse.ok(service.createObjectType(t));
    }

    @RequirePerm("ontology:edit")
    @PutMapping("/object-types/{id}")
    public ApiResponse<Void> updateObjectType(@PathVariable Long id, @RequestBody ObjectType t) {
        service.updateObjectType(id, t);
        return ApiResponse.ok();
    }

    @RequirePerm("ontology:edit")
    @DeleteMapping("/object-types/{id}")
    public ApiResponse<Void> deleteObjectType(@PathVariable Long id, @RequestParam(required = false) Long domainId) {
        service.deleteObjectType(id, domainId);
        return ApiResponse.ok();
    }

    @RequirePerm("ontology:edit")
    @PostMapping("/object-types/{id}/properties")
    public ApiResponse<Void> addProperty(@PathVariable Long id, @RequestParam Long domainId,
                                         @RequestBody PropertyDefinition property) {
        service.changeProperty(domainId, id, null, property);
        return ApiResponse.ok();
    }

    @RequirePerm("ontology:edit")
    @PutMapping("/object-types/{id}/properties/{code}")
    public ApiResponse<Void> editProperty(@PathVariable Long id, @RequestParam Long domainId,
                                          @PathVariable String code, @RequestBody PropertyDefinition property) {
        service.changeProperty(domainId, id, code, property);
        return ApiResponse.ok();
    }

    @RequirePerm("ontology:edit")
    @DeleteMapping("/object-types/{id}/properties/{code}")
    public ApiResponse<Void> deleteProperty(@PathVariable Long id, @RequestParam Long domainId, @PathVariable String code) {
        service.changeProperty(domainId, id, code, null);
        return ApiResponse.ok();
    }

    // ---------- 关系类型 ----------

    @GetMapping("/relation-types")
    public ApiResponse<List<RelationType>> listRelationTypes(@RequestParam Long domainId,
                                                              @RequestParam(required = false) Long versionId) {
        return ApiResponse.ok(service.listRelationTypes(domainId, versionId));
    }

    @RequirePerm("ontology:edit")
    @PostMapping("/relation-types")
    public ApiResponse<RelationType> createRelationType(@RequestBody RelationType t) {
        return ApiResponse.ok(service.createRelationType(t));
    }

    @RequirePerm("ontology:edit")
    @PutMapping("/relation-types/{id}")
    public ApiResponse<Void> updateRelationType(@PathVariable Long id, @RequestBody RelationType t) {
        service.updateRelationType(id, t);
        return ApiResponse.ok();
    }

    @RequirePerm("ontology:edit")
    @DeleteMapping("/relation-types/{id}")
    public ApiResponse<Void> deleteRelationType(@PathVariable Long id, @RequestParam(required = false) Long domainId,
                                                @RequestParam(defaultValue = "0") int confirmedEdges) {
        service.deleteRelationType(id, domainId, confirmedEdges);
        return ApiResponse.ok();
    }

    // ---------- 实例 ----------

    @GetMapping("/instances")
    public ApiResponse<List<OntInstance>> listInstances(@RequestParam Long domainId,
                                                        @RequestParam(required = false) Long typeId) {
        return ApiResponse.ok(service.listInstances(domainId, typeId));
    }

    @RequirePerm("ontology:edit")
    @PostMapping("/instances")
    public ApiResponse<OntInstance> createInstance(@RequestBody InstanceReq req) {
        return ApiResponse.ok(service.createInstance(req));
    }

    @RequirePerm("ontology:edit")
    @PutMapping("/instances/{id}")
    public ApiResponse<OntInstance> updateInstance(@PathVariable Long id, @RequestBody InstanceReq req) {
        return ApiResponse.ok(service.updateInstance(id, req));
    }

    @RequirePerm("ontology:edit")
    @DeleteMapping("/instances/{id}")
    public ApiResponse<Void> deleteInstance(@PathVariable Long id) {
        service.deleteInstance(id);
        return ApiResponse.ok();
    }

    // ---------- 边 ----------

    @GetMapping("/edges")
    public ApiResponse<List<OntEdge>> listEdges(@RequestParam Long domainId) {
        return ApiResponse.ok(service.listEdges(domainId));
    }

    @RequirePerm("ontology:edit")
    @PostMapping("/edges")
    public ApiResponse<OntEdge> createEdge(@RequestBody EdgeReq req) {
        return ApiResponse.ok(service.createEdge(req));
    }

    @RequirePerm("ontology:edit")
    @DeleteMapping("/edges/{id}")
    public ApiResponse<Void> deleteEdge(@PathVariable Long id) {
        service.deleteEdge(id);
        return ApiResponse.ok();
    }

    // ---------- 图 ----------

    @GetMapping("/graph")
    public ApiResponse<GraphVO> graph(@RequestParam Long domainId) {
        return ApiResponse.ok(service.getGraph(domainId));
    }

    @RequirePerm("ontology:edit")
    @PostMapping("/graph/reindex")
    public ApiResponse<GraphVO> reindex(@RequestParam Long domainId) {
        return ApiResponse.ok(service.reindex(domainId));
    }
}
