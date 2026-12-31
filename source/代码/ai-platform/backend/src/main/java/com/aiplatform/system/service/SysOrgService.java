package com.aiplatform.system.service;

import com.aiplatform.common.BizException;
import com.aiplatform.system.entity.SysOrg;
import com.aiplatform.system.mapper.SysOrgMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.*;

@Service
@RequiredArgsConstructor
public class SysOrgService {

    private final SysOrgMapper orgMapper;

    /** 组织树（根节点 parentId = 0） */
    public List<SysOrg> tree() {
        List<SysOrg> all = orgMapper.listAll();
        Map<Long, SysOrg> map = new LinkedHashMap<>();
        for (SysOrg o : all) {
            o.setChildren(new ArrayList<>());
            map.put(o.getId(), o);
        }
        List<SysOrg> roots = new ArrayList<>();
        for (SysOrg o : all) {
            SysOrg parent = o.getParentId() == null ? null : map.get(o.getParentId());
            if (parent == null || parent.getId().equals(o.getId())) {
                roots.add(o);
            } else {
                parent.getChildren().add(o);
            }
        }
        return roots;
    }

    public List<SysOrg> listAll() {
        return orgMapper.listAll();
    }

    public SysOrg create(SysOrg o) {
        validate(o);
        if (o.getParentId() == null) {
            o.setParentId(0L);
        }
        if (o.getParentId() != 0 && orgMapper.get(o.getParentId()) == null) {
            throw new BizException("上级组织不存在");
        }
        if (orgMapper.getByCode(o.getCode()) != null) {
            throw new BizException("组织编码已存在");
        }
        if (o.getSort() == null) {
            o.setSort(0);
        }
        if (o.getStatus() == null) {
            o.setStatus(1);
        }
        orgMapper.insert(o);
        return o;
    }

    public void update(Long id, SysOrg o) {
        SysOrg old = orgMapper.get(id);
        if (old == null) {
            throw new BizException("组织不存在");
        }
        validate(o);
        Long parentId = o.getParentId() == null ? 0L : o.getParentId();
        if (parentId != 0) {
            if (parentId.equals(id)) {
                throw new BizException("上级组织不能是自己");
            }
            if (orgMapper.get(parentId) == null) {
                throw new BizException("上级组织不存在");
            }
            if (subtreeIds(id).contains(parentId)) {
                throw new BizException("上级组织不能是自己的下级");
            }
        }
        SysOrg same = orgMapper.getByCode(o.getCode());
        if (same != null && !same.getId().equals(id)) {
            throw new BizException("组织编码已存在");
        }
        o.setId(id);
        o.setParentId(parentId);
        if (o.getSort() == null) {
            o.setSort(old.getSort());
        }
        if (o.getStatus() == null) {
            o.setStatus(old.getStatus());
        }
        orgMapper.update(o);
    }

    public void delete(Long id) {
        if (orgMapper.get(id) == null) {
            throw new BizException("组织不存在");
        }
        if (orgMapper.countChildren(id) > 0) {
            throw new BizException("该组织下还有下级组织，不能删除");
        }
        if (orgMapper.countUsers(id) > 0) {
            throw new BizException("该组织下还有用户，不能删除");
        }
        orgMapper.delete(id);
    }

    /** 某组织及其所有下级的 id 集合（应用层递归，不写 WITH RECURSIVE） */
    public Set<Long> subtreeIds(Long rootId) {
        List<SysOrg> all = orgMapper.listAll();
        Map<Long, List<Long>> childrenMap = new HashMap<>();
        for (SysOrg o : all) {
            childrenMap.computeIfAbsent(o.getParentId() == null ? 0L : o.getParentId(), k -> new ArrayList<>()).add(o.getId());
        }
        Set<Long> result = new LinkedHashSet<>();
        Deque<Long> queue = new ArrayDeque<>();
        queue.add(rootId);
        while (!queue.isEmpty()) {
            Long cur = queue.poll();
            if (!result.add(cur)) {
                continue;
            }
            queue.addAll(childrenMap.getOrDefault(cur, List.of()));
        }
        return result;
    }

    private void validate(SysOrg o) {
        if (!StringUtils.hasText(o.getCode()) || !StringUtils.hasText(o.getName())) {
            throw new BizException("组织编码和名称不能为空");
        }
        if (o.getCode().length() > 64 || o.getName().length() > 128) {
            throw new BizException("组织编码或名称过长");
        }
    }
}
