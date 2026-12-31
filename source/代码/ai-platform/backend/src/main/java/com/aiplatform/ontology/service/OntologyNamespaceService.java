package com.aiplatform.ontology.service;

import com.aiplatform.common.BizException;
import com.aiplatform.ontology.entity.Domain;
import com.aiplatform.ontology.mapper.DomainMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 本体命名空间（域分层）服务。
 *
 * 树结构用物化路径表达：path = '/1/7/12/'，level 为深度。
 * 子树查询走 path 前缀匹配（idx_domain_path），移动节点时级联改写整棵子树的 path。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OntologyNamespaceService {

    /** 命名空间最大深度，超过则拒绝（防御异常数据导致的递归过深） */
    public static final int MAX_LEVEL = 8;

    private final DomainMapper domainMapper;

    // ==================== 查询 ====================

    /** 全部域（按层级 + 排序号），带子域数与已发布版本号 */
    public List<Domain> listTree() {
        List<Domain> all = domainMapper.list();
        for (Domain d : all) {
            d.setChildCount(domainMapper.countChildren(d.getId()));
        }
        return all;
    }

    /** 某域的子树（含自身） */
    public List<Domain> listSubtree(Long domainId) {
        Domain d = domainMapper.get(domainId);
        if (d == null) {
            return List.of();
        }
        return domainMapper.listSubtree(d.getPath());
    }

    // ==================== 增删改 ====================

    @Transactional
    public Domain create(Domain req) {
        if (req == null || !StringUtils.hasText(req.getCode()) || !StringUtils.hasText(req.getName())) {
            throw new BizException("域编码和名称必填");
        }
        String code = req.getCode().trim();
        if (domainMapper.getByCode(code) != null) {
            throw new BizException("域编码「" + code + "」已存在");
        }
        Domain parent = null;
        if (req.getParentId() != null) {
            parent = domainMapper.get(req.getParentId());
            if (parent == null) {
                throw new BizException("父域不存在");
            }
        }
        int level = parent == null ? 0 : (parent.getLevel() == null ? 0 : parent.getLevel()) + 1;
        if (level > MAX_LEVEL) {
            throw new BizException("命名空间层级不能超过 " + MAX_LEVEL + " 层");
        }

        Domain d = new Domain();
        d.setCode(code);
        d.setName(req.getName().trim());
        d.setDescription(req.getDescription());
        d.setParentId(parent == null ? null : parent.getId());
        d.setLevel(level);
        d.setNamespaceType(resolveNsType(req.getNamespaceType(), parent, level));
        d.setSortNo(req.getSortNo() == null ? 0 : req.getSortNo());
        // path 依赖自增 id，先写占位符，插入后再回填真实 path
        d.setPath("/");
        domainMapper.insert(d);
        // 插入后才知道 id，用它拼 path（根节点 /id/，子节点 = 父path + id/）
        String parentPath = parent == null ? "" : normalizePath(parent.getPath(), parent.getId());
        d.setPath(parentPath + d.getId() + "/");
        if (parent == null && !d.getPath().startsWith("/")) {
            d.setPath("/" + d.getPath());
        }
        domainMapper.update(d);
        return domainMapper.get(d.getId());
    }

    @Transactional
    public Domain update(Long id, Domain req) {
        Domain old = domainMapper.get(id);
        if (old == null) {
            throw new BizException("域不存在");
        }
        if (!StringUtils.hasText(req.getName())) {
            throw new BizException("域名称必填");
        }
        // 换父节点：先做移动（含环路检测与子树 path/level 重算），移动会自行落库
        boolean parentChanged = req.getParentId() != null
                ? !req.getParentId().equals(old.getParentId())
                : old.getParentId() != null;
        if (parentChanged) {
            move(id, req.getParentId());
            old = domainMapper.get(id);
        }
        // 移动后再改其它字段（用最新的 old，避免用旧 path 覆盖移动结果）
        old.setName(req.getName().trim());
        old.setDescription(req.getDescription());
        if (StringUtils.hasText(req.getNamespaceType())) {
            old.setNamespaceType(req.getNamespaceType());
        }
        if (req.getSortNo() != null) {
            old.setSortNo(req.getSortNo());
        }
        domainMapper.update(old);
        return domainMapper.get(id);
    }

    /** 移动域到新父节点，级联改写子树 path / level */
    @Transactional
    public void move(Long id, Long newParentId) {
        Domain node = domainMapper.get(id);
        if (node == null) {
            throw new BizException("域不存在");
        }
        if (newParentId != null && newParentId.equals(id)) {
            throw new BizException("不能把域挂到自己下面");
        }
        Domain parent = null;
        if (newParentId != null) {
            parent = domainMapper.get(newParentId);
            if (parent == null) {
                throw new BizException("目标父域不存在");
            }
            // 环路检测：目标父域不能在自己的子树里
            String parentPath = normalizePath(parent.getPath(), parent.getId());
            if (parentPath.contains("/" + id + "/")) {
                throw new BizException("不能把域移动到自己的子域下");
            }
        }
        int newLevel = parent == null ? 0 : (parent.getLevel() == null ? 0 : parent.getLevel()) + 1;
        int levelDelta = newLevel - (node.getLevel() == null ? 0 : node.getLevel());
        if (newLevel > MAX_LEVEL) {
            throw new BizException("命名空间层级不能超过 " + MAX_LEVEL + " 层");
        }

        String oldPath = normalizePath(node.getPath(), id);
        String newPath = (parent == null ? "" : normalizePath(parent.getPath(), parent.getId())) + id + "/";
        if (parent == null && !newPath.startsWith("/")) {
            newPath = "/" + newPath;
        }

        // 先改自身
        node.setParentId(parent == null ? null : parent.getId());
        node.setPath(newPath);
        node.setLevel(newLevel);
        domainMapper.update(node);

        // 再改子树：把所有以 oldPath 开头的 path 换成 newPath 前缀，level 加 delta
        if (oldPath != null && !oldPath.equals(newPath)) {
            // 去掉前导斜杠后的相对前缀，兼容库中历史数据缺斜杠的情况
            String oldRel = oldPath.startsWith("/") ? oldPath.substring(1) : oldPath;
            String newRel = newPath.startsWith("/") ? newPath.substring(1) : newPath;
            for (Domain c : domainMapper.listSubtree(subtreePrefix(oldPath, id))) {
                if (c.getId().equals(id)) {
                    continue;
                }
                String cp = c.getPath() == null ? "" : c.getPath();
                String cpRel = cp.startsWith("/") ? cp.substring(1) : cp;
                if (cpRel.startsWith(oldRel)) {
                    c.setPath(newRel + cpRel.substring(oldRel.length()));
                }
                c.setLevel((c.getLevel() == null ? 0 : c.getLevel()) + levelDelta);
                domainMapper.update(c);
            }
        }
    }

    /** 删除域及其整棵子树（返回被删的域 id 列表，供调用方级联清理数据） */
    @Transactional
    public List<Long> collectSubtreeIds(Long id) {
        Domain node = domainMapper.get(id);
        if (node == null) {
            return List.of();
        }
        List<Domain> subtree = domainMapper.listSubtree(subtreePrefix(node.getPath(), node.getId()));
        List<Long> ids = new ArrayList<>();
        for (Domain d : subtree) {
            ids.add(d.getId());
        }
        return ids;
    }

    /** 校验父域 id 合法性（编辑/移动时用） */
    public void validateParent(Long domainId, Long parentId) {
        if (parentId == null) {
            return;
        }
        if (domainId != null && domainId.equals(parentId)) {
            throw new BizException("不能把域挂到自己下面");
        }
        Domain parent = domainMapper.get(parentId);
        if (parent == null) {
            throw new BizException("父域不存在");
        }
        if (domainId != null) {
            Set<Long> seen = new HashSet<>();
            Long cur = parentId;
            while (cur != null && seen.add(cur)) {
                if (cur.equals(domainId)) {
                    throw new BizException("不能把域移动到自己的子域下");
                }
                Domain d = domainMapper.get(cur);
                cur = d == null ? null : d.getParentId();
            }
        }
    }

    /** 子树查询用的 path 前缀：'/1/7/12/' -> '/1/7/12'（去掉尾斜杠，配合 LIKE 前缀匹配） */
    private static String subtreePrefix(String path, Long selfId) {
        String p = normalizePath(path, selfId);
        return p.endsWith("/") ? p.substring(0, p.length() - 1) : p;
    }

    /** 规范化 path：确保形如 /1/7/12/（首尾斜杠齐全）；path 缺失时按自身 id 兜底 */
    private static String normalizePath(String path, Long selfId) {
        String p = path == null ? "" : path.trim();
        if (p.isEmpty()) {
            return "/" + selfId + "/";
        }
        if (!p.startsWith("/")) {
            p = "/" + p;
        }
        if (!p.endsWith("/")) {
            p = p + "/";
        }
        return p;
    }

    private String resolveNsType(String requested, Domain parent, int level) {        if (StringUtils.hasText(requested)) {
            return requested;
        }
        if (parent == null) {
            return Domain.NS_ROOT;
        }
        // 根的下一层默认视为共享语义层（企业基础领域 / 企业共享语义）
        if (level == 1) {
            return Domain.NS_SHARED;
        }
        return Domain.NS_DOMAIN;
    }
}
