package com.aiplatform.workflow.service;

import com.aiplatform.auth.LoginUser;
import com.aiplatform.auth.UserContext;
import com.aiplatform.common.BizException;
import com.aiplatform.system.entity.SysRole;
import com.aiplatform.system.mapper.SysRoleMapper;
import com.aiplatform.workflow.dto.ApprovalReq;
import com.aiplatform.workflow.dto.ApprovalVO;
import com.aiplatform.workflow.dto.WorkflowRunVO;
import com.aiplatform.workflow.entity.WorkflowApproval;
import com.aiplatform.workflow.entity.WorkflowDef;
import com.aiplatform.workflow.entity.WorkflowRun;
import com.aiplatform.workflow.mapper.WorkflowApprovalMapper;
import com.aiplatform.workflow.mapper.WorkflowRunMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/** 工作流人工审批：待办列表、通过 / 驳回、审批记录 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WorkflowApprovalService {

    private static final int MAX_LIST = 100;

    private final WorkflowApprovalMapper approvalMapper;
    private final WorkflowRunMapper runMapper;
    private final WorkflowService workflowService;
    private final WorkflowEngine engine;
    private final SysRoleMapper roleMapper;

    /** 待办：当前用户角色匹配审批角色且状态 PENDING */
    public List<ApprovalVO> todo(String status) {
        LoginUser cur = UserContext.require();
        List<String> roleCodes = new ArrayList<>();
        for (SysRole r : roleMapper.listByUserId(cur.getUserId())) {
            if (Integer.valueOf(1).equals(r.getStatus())) {
                roleCodes.add(r.getCode());
            }
        }
        String st = status == null || status.isBlank() ? "PENDING" : status.trim().toUpperCase();
        List<ApprovalVO> out = new ArrayList<>();
        for (WorkflowApproval a : approvalMapper.listTodo(st, roleCodes, MAX_LIST)) {
            out.add(toVO(a));
        }
        return out;
    }

    /** 全部审批记录（有 workflow:approve 权限即可看） */
    public List<ApprovalVO> listAll(String status) {
        String st = status == null || status.isBlank() ? null : status.trim().toUpperCase();
        List<ApprovalVO> out = new ArrayList<>();
        for (WorkflowApproval a : approvalMapper.listAll(st, MAX_LIST)) {
            out.add(toVO(a));
        }
        return out;
    }

    /** 审批操作：通过 / 驳回。校验角色、状态、运行态，随后由引擎续跑或终止 */
    @Transactional
    public WorkflowRunVO decide(Long approvalId, ApprovalReq req) {
        LoginUser cur = UserContext.require();
        if (req == null || !"APPROVE".equalsIgnoreCase(String.valueOf(req.getDecision()))
                && !"REJECT".equalsIgnoreCase(String.valueOf(req.getDecision()))) {
            throw new BizException("审批决定只能是 APPROVE 或 REJECT");
        }
        WorkflowApproval a = approvalMapper.get(approvalId);
        if (a == null) {
            throw new BizException("审批任务不存在");
        }
        if (!"PENDING".equals(a.getStatus())) {
            throw new BizException("该审批任务已处理（" + a.getStatus() + "）");
        }
        if (!canApprove(cur, a.getRoleCode())) {
            throw new BizException("你的角色无权审批该任务，需要角色：" + a.getRoleCode());
        }
        WorkflowRun run = runMapper.get(a.getRunId());
        if (run == null) {
            throw new BizException("运行记录不存在");
        }
        if (!WorkflowEngine.STATUS_WAITING.equals(run.getStatus())) {
            throw new BizException("运行记录不在等待审批状态（" + run.getStatus() + "）");
        }
        WorkflowDef wf = workflowService.requireVisible(run.getWorkflowId());
        String decision = req.getDecision().trim().toUpperCase();
        return engine.resume(wf, run, a, decision, req.getComment(), cur);
    }

    /** 是否拥有审批角色：ADMIN 超管放行；否则按用户角色 code 匹配 */
    private boolean canApprove(LoginUser cur, String roleCode) {
        if (cur.isAdmin()) {
            return true;
        }
        for (SysRole r : roleMapper.listByUserId(cur.getUserId())) {
            if (Integer.valueOf(1).equals(r.getStatus()) && roleCode.equalsIgnoreCase(r.getCode())) {
                return true;
            }
        }
        return false;
    }

    private ApprovalVO toVO(WorkflowApproval a) {
        ApprovalVO vo = new ApprovalVO();
        vo.setId(a.getId());
        vo.setRunId(a.getRunId());
        vo.setWorkflowId(a.getWorkflowId());
        vo.setWorkflowName(a.getWorkflowName());
        vo.setNodeId(a.getNodeId());
        vo.setNodeLabel(a.getNodeLabel());
        vo.setRoleCode(a.getRoleCode());
        vo.setStatus(a.getStatus());
        vo.setComment(a.getComment());
        vo.setApproverId(a.getApproverId());
        vo.setApproverName(a.getApproverName());
        vo.setSubmitterName(a.getSubmitterName());
        vo.setQuestion(a.getQuestion());
        vo.setDecidedAt(a.getDecidedAt());
        vo.setCreatedAt(a.getCreatedAt());
        return vo;
    }
}
