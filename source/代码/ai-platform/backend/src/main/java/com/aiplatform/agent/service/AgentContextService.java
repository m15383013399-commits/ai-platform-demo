package com.aiplatform.agent.service;

import com.aiplatform.agent.dto.OntEdgeFact;
import com.aiplatform.agent.dto.OntFacts;
import com.aiplatform.agent.dto.OntInstanceFact;
import com.aiplatform.common.BizException;
import com.aiplatform.ontology.entity.*;
import com.aiplatform.ontology.mapper.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * 智能体本体上下文召回（无向量依赖）：按问题关键词给实例打分（名称/属性值/属性名+值），
 * 取 TopN 再从种子实例沿边扩展相邻实体，返回选中实例与两端都在选中集内的关系。
 * 问题未命中任何实例时，若直接点名了对象类型（如「控制措施清单」）则按该类型返回前 N 条。
 */
@Service
@RequiredArgsConstructor
public class AgentContextService {

    private static final int MAX_EDGES = 60;

    /** 常见问句二元组，避免干扰打分 */
    private static final Set<String> STOP = Set.copyOf(List.of(
            "哪些", "什么", "怎么", "如何", "怎样", "请问", "一下", "可以", "是否", "多少", "帮我",
            "告诉", "关于", "以及", "还有", "有哪", "哪个", "这个", "那个", "我们", "公司", "企业",
            "集团", "需要", "应该", "相关", "情况", "具体", "介绍", "说明", "列出", "分别", "或者",
            "但是", "因为", "所以", "的是", "有什", "么是", "包括", "包含", "主要", "目前", "现在",
            "是什", "么风", "些风", "些措", "些制"));

    /** 种子邻域最大跳数：异常 → 命中条款/制度 → 合同 → 同合同条款/相对方/项目 → 同合同其它异常 */
    private static final int SEED_MAX_DEPTH = 4;
    /** 种子邻域内同一对象类型的实例上限（避免同类实例挤占其它类型） */
    private static final int SEED_TYPE_CAP = 3;
    /** 邻域扩展顺序：先业务主干（条款/制度/合同），再周边主体（相对方/项目），同类异常排后避免把其他异常当主角 */
    private static final List<String> SEED_TYPE_ORDER =
            List.of("CLAUSE", "POLICY", "CONTRACT", "PARTY", "PROJECT", "ANOMALY");

    private final DomainMapper domainMapper;
    private final ObjectTypeMapper objectTypeMapper;
    private final RelationTypeMapper relationTypeMapper;
    private final OntInstanceMapper instanceMapper;
    private final OntEdgeMapper edgeMapper;
    private final ObjectMapper om;

    public OntFacts retrieve(Long domainId, String question, int maxInstances) {
        return retrieve(domainId, question, null, maxInstances);
    }

    public OntFacts retrieve(Long domainId, String question, String hint, int maxInstances) {
        return retrieve(domainId == null ? List.of() : List.of(domainId), question, hint, maxInstances);
    }

    /**
     * 多本体域合并召回：按域分配实例预算（总数仍受 maxInstances 限制），合并实例与关系。
     * 单域时与旧逻辑完全一致；某域召回不足时，剩余预算自动让给后面的域。
     *
     * 命名空间分层：绑定一个父域时，默认连同其全部子域一起召回（includeSubtree=true），
     * 这样「企业共享语义」下的各业务域实例都能被检索到。
     *
     * @param hint 多轮追问的上下文提示（如上一轮用户提问）；本轮问题未点出完整实体名时，
     *             用 hint 中的实体名作为种子并展开其关联，避免追问脱离前文主题
     */
    public OntFacts retrieve(List<Long> domainIds, String question, String hint, int maxInstances) {
        return retrieve(domainIds, question, hint, maxInstances, true);
    }

    /**
     * @param includeSubtree 是否把绑定域的子域一并纳入召回
     */
    public OntFacts retrieve(List<Long> domainIds, String question, String hint, int maxInstances,
                             boolean includeSubtree) {
        OntFacts out = new OntFacts();
        out.setDomainIds(new ArrayList<>());
        out.setInstances(new ArrayList<>());
        out.setEdges(new ArrayList<>());
        if (domainIds == null || domainIds.isEmpty() || question == null || question.isBlank()) {
            return out;
        }
        List<Long> valid = new ArrayList<>();
        for (Long id : domainIds) {
            if (id != null && !valid.contains(id) && domainMapper.get(id) != null) {
                valid.add(id);
            }
        }
        if (valid.isEmpty()) {
            return out;
        }
        if (valid.size() == 1) {
            OntFacts one = retrieveOne(valid.get(0), question, hint, maxInstances, includeSubtree);
            one.setDomainIds(new ArrayList<>(valid));
            return one;
        }
        int limit = Math.max(1, Math.min(maxInstances, 20));
        List<String> names = new ArrayList<>();
        List<OntInstanceFact> instances = new ArrayList<>();
        List<OntEdgeFact> edges = new ArrayList<>();
        int n = valid.size();
        for (int i = 0; i < n; i++) {
            int remaining = limit - instances.size();
            if (remaining <= 0) {
                break;
            }
            Long did = valid.get(i);
            Domain domain = domainMapper.get(did);
            if (domain == null) {
                continue;
            }
            int budget = Math.max(1, remaining / (n - i));
            OntFacts part = retrieveOne(did, question, hint, Math.min(budget, remaining), includeSubtree);
            names.add(domain.getName());
            if (part.getInstances() != null) {
                for (OntInstanceFact f : part.getInstances()) {
                    f.setDomainName(domain.getName());
                    instances.add(f);
                }
            }
            if (part.getEdges() != null) {
                edges.addAll(part.getEdges());
            }
        }
        out.setDomainIds(valid);
        out.setDomainId(valid.get(0));
        out.setDomainName(String.join("、", names));
        out.setInstances(instances);
        out.setEdges(edges);
        return out;
    }

    /** 取实例所属域的名称（子树召回时区分不同子域） */
    private String scopeNameOf(List<Long> scope, Long instanceDomainId, String fallback) {
        if (scope.size() <= 1 || instanceDomainId == null) {
            return fallback;
        }
        Domain d = domainMapper.get(instanceDomainId);
        return d == null ? fallback : d.getName();
    }

    /** 展开某域为「自身 + 全部子孙域」的 id 集合 */
    private List<Long> expandSubtree(Long domainId) {        List<Long> ids = new ArrayList<>();
        Domain d = domainMapper.get(domainId);
        if (d == null) {
            return ids;
        }
        ids.add(domainId);
        if (d.getPath() != null && !d.getPath().isBlank()) {
            // 子树前缀：去掉尾斜杠后做 LIKE 前缀匹配（'/13' 能匹配 '/13/' 与 '/13/14/'）
            String p = d.getPath();
            if (!p.startsWith("/")) p = "/" + p;
            while (p.endsWith("/")) p = p.substring(0, p.length() - 1);
            for (Domain c : domainMapper.listSubtree(p)) {
                if (!c.getId().equals(domainId)) {
                    ids.add(c.getId());
                }
            }
        }
        return ids;
    }

    /**
     * 按种子实例做确定性邻域召回（图谱「问智能体 / 异常解读」）：种子 1 条 + 沿边 BFS（最多 3 跳），
     * 同层按类型优先级排序、同一类型最多 3 条，总预算 maxInstances（上限 20）；返回实例首条即种子。
     * 与问题关键词无关，因此「这个异常怎么回事」这类不含实体名的问题也能拿到完整上下文。
     */
    public OntFacts retrieveBySeed(Long domainId, Long instanceId, int maxInstances) {
        if (instanceId == null) throw new BizException("种子实例 id 必填");
        return retrieveBySeeds(domainId, List.of(instanceId), maxInstances);
    }

    /**
     * 批量种子聚合解读：全部异常都作为锚点必选，再合并各自的邻域；总预算仍受 maxInstances（≤20）约束，
     * 且 budget 至少能装下全部种子。单异常场景等价于 retrieveBySeed。
     */
    public OntFacts retrieveBySeeds(Long domainId, List<Long> instanceIds, int maxInstances) {
        if (domainId == null) throw new BizException("种子实例所属本体域必填");
        if (instanceIds == null || instanceIds.isEmpty()) throw new BizException("种子实例 id 必填");
        LinkedHashSet<Long> seedSet = new LinkedHashSet<>();
        for (Long id : instanceIds) {
            if (id != null) seedSet.add(id);
        }
        if (seedSet.isEmpty()) throw new BizException("种子实例 id 必填");
        if (seedSet.size() > 20) throw new BizException("批量解读一次最多选择 20 个异常");
        Domain domain = domainMapper.get(domainId);
        if (domain == null) throw new BizException("本体域不存在");
        OntFacts out = new OntFacts();
        out.setDomainId(domainId);
        out.setDomainIds(new ArrayList<>(List.of(domainId)));
        out.setDomainName(domain.getName());
        out.setInstances(new ArrayList<>());
        out.setEdges(new ArrayList<>());
        int limit = Math.max(Math.max(1, Math.min(maxInstances, 20)), seedSet.size());

        // 召回范围：种子所在域 + 子树（与绑定父域的召回范围保持一致）
        List<Long> scope = expandSubtree(domainId);
        Map<Long, ObjectType> typeMap = new HashMap<>();
        for (ObjectType t : objectTypeMapper.listByDomains(scope)) typeMap.put(t.getId(), t);
        Map<Long, RelationType> relMap = new HashMap<>();
        for (RelationType r : relationTypeMapper.listByDomains(scope)) relMap.put(r.getId(), r);
        Map<Long, OntInstance> instById = new HashMap<>();
        for (OntInstance i : instanceMapper.listByDomains(scope, null)) instById.put(i.getId(), i);
        List<OntInstance> seeds = new ArrayList<>();
        for (Long id : seedSet) {
            OntInstance s = instById.get(id);
            if (s == null) {
                throw new BizException("图谱实例 #" + id + " 不存在或不属于当前本体域，请刷新图谱后重试");
            }
            seeds.add(s);
        }
        OntInstance seed = seeds.get(0);

        // 无向邻接表 + 全部边（后续只用两端都在选中集内的边）
        List<OntEdge> edges = edgeMapper.listByDomains(scope);
        Map<Long, List<Long>> adj = new HashMap<>();
        for (OntEdge e : edges) {
            Long s = e.getSrcInstanceId();
            Long d = e.getDstInstanceId();
            if (s == null || d == null || s.equals(d)) continue;
            adj.computeIfAbsent(s, k -> new ArrayList<>()).add(d);
            adj.computeIfAbsent(d, k -> new ArrayList<>()).add(s);
        }

        LinkedHashSet<Long> picked = new LinkedHashSet<>();
        Map<String, Integer> typeCount = new HashMap<>();
        for (OntInstance s : seeds) {
            picked.add(s.getId());
            typeCount.merge(typeCodeOf(typeMap.get(s.getObjectTypeId())), 1, Integer::sum);
        }
        ObjectType seedType = typeMap.get(seed.getObjectTypeId());

        List<Long> frontier = new ArrayList<>(seedSet);
        for (int depth = 0; depth < SEED_MAX_DEPTH && picked.size() < limit && !frontier.isEmpty(); depth++) {
            LinkedHashSet<Long> layer = new LinkedHashSet<>();
            for (Long id : frontier) {
                // 制度是可被多条异常共同引用的「依据」而不是结构主干：只作为叶子带出，不再从它继续扩散，
                // 否则会把其它合同上「违反同一制度」的无关异常拉进当前上下文
                if (depth > 0 && isPolicy(instById.get(id), typeMap)) continue;
                for (Long nb : adj.getOrDefault(id, List.of())) {
                    if (instById.containsKey(nb) && !picked.contains(nb)) layer.add(nb);
                }
            }
            if (layer.isEmpty()) break;
            List<Long> candidates = new ArrayList<>(layer);
            candidates.sort((a, b) -> {
                int c = Integer.compare(seedPriority(instById.get(a), typeMap),
                        seedPriority(instById.get(b), typeMap));
                return c != 0 ? c : Long.compare(a, b);
            });
            List<Long> next = new ArrayList<>();
            for (Long id : candidates) {
                if (picked.size() >= limit) break;
                OntInstance inst = instById.get(id);
                String code = typeCodeOf(typeMap.get(inst.getObjectTypeId()));
                int used = typeCount.getOrDefault(code, 0);
                if (used >= SEED_TYPE_CAP) continue;
                picked.add(id);
                typeCount.put(code, used + 1);
                next.add(id);
            }
            frontier = next;
        }

        List<OntInstanceFact> factInstances = new ArrayList<>();
        for (Long id : picked) {
            OntInstance inst = instById.get(id);
            ObjectType t = typeMap.get(inst.getObjectTypeId());
            OntInstanceFact f = new OntInstanceFact();
            f.setId(inst.getId());
            f.setName(inst.getName());
            f.setTypeCode(t == null ? null : t.getCode());
            f.setTypeName(t == null ? "未分类" : t.getName());
            f.setProps(parseProps(inst.getPropsJson()));
            f.setDomainName(scopeNameOf(scope, inst.getDomainId(), out.getDomainName()));
            factInstances.add(f);
        }
        List<OntEdgeFact> factEdges = new ArrayList<>();
        for (OntEdge e : edges) {
            if (!picked.contains(e.getSrcInstanceId()) || !picked.contains(e.getDstInstanceId())) continue;
            if (factEdges.size() >= MAX_EDGES) break;
            OntInstance s = instById.get(e.getSrcInstanceId());
            OntInstance d = instById.get(e.getDstInstanceId());
            if (s == null || d == null) continue;
            RelationType rt = relMap.get(e.getRelationTypeId());
            ObjectType st = typeMap.get(s.getObjectTypeId());
            ObjectType dt = typeMap.get(d.getObjectTypeId());
            OntEdgeFact f = new OntEdgeFact();
            f.setRelationCode(rt == null ? null : rt.getCode());
            f.setRelationName(rt == null ? "关联" : rt.getName());
            f.setSrcName(s.getName());
            f.setSrcTypeName(st == null ? "未分类" : st.getName());
            f.setDstName(d.getName());
            f.setDstTypeName(dt == null ? "未分类" : dt.getName());
            factEdges.add(f);
        }
        out.setInstances(factInstances);
        out.setEdges(factEdges);
        out.setSeedId(seed.getId());
        out.setSeedName(seed.getName());
        out.setSeedTypeName(seedType == null ? "实例" : seedType.getName());
        out.setSeedIds(new ArrayList<>(seedSet));
        List<String> seedNames = new ArrayList<>();
        for (OntInstance s : seeds) {
            seedNames.add(s.getName());
        }
        out.setSeedNames(seedNames);
        return out;
    }

    private static String typeCodeOf(ObjectType t) {
        return t == null || t.getCode() == null ? "?" : t.getCode().toUpperCase(Locale.ROOT);
    }

    private static int seedPriority(OntInstance inst, Map<Long, ObjectType> typeMap) {
        if (inst == null) return 99;
        int idx = SEED_TYPE_ORDER.indexOf(typeCodeOf(typeMap.get(inst.getObjectTypeId())));
        return idx < 0 ? SEED_TYPE_ORDER.size() : idx;
    }

    private static boolean isPolicy(OntInstance inst, Map<Long, ObjectType> typeMap) {
        return inst != null && "POLICY".equals(typeCodeOf(typeMap.get(inst.getObjectTypeId())));
    }

    private OntFacts retrieveOne(Long domainId, String question, String hint, int maxInstances) {
        return retrieveOne(domainId, question, hint, maxInstances, false);
    }

    /**
     * 单个绑定域的召回。includeSubtree=true 时连同全部子域的实例 / 关系一起参与。
     */
    private OntFacts retrieveOne(Long domainId, String question, String hint, int maxInstances,
                                  boolean includeSubtree) {
        OntFacts out = new OntFacts();
        out.setDomainId(domainId);
        out.setInstances(new ArrayList<>());
        out.setEdges(new ArrayList<>());
        if (domainId == null || question == null || question.isBlank()) {
            return out;
        }
        Domain domain = domainMapper.get(domainId);
        if (domain == null) {
            return out;
        }
        out.setDomainName(domain.getName());
        int limit = Math.max(1, Math.min(maxInstances, 20));

        // 参与召回的域集合：自身（+ 子树）
        List<Long> scope = includeSubtree ? expandSubtree(domainId) : List.of(domainId);

        Map<Long, ObjectType> typeMap = new HashMap<>();
        List<ObjectType> types = scope.size() == 1
                ? objectTypeMapper.listByDomain(domainId)
                : objectTypeMapper.listByDomains(scope);
        for (ObjectType t : types) {
            typeMap.put(t.getId(), t);
        }
        Map<Long, RelationType> relMap = new HashMap<>();
        List<RelationType> rels = scope.size() == 1
                ? relationTypeMapper.listByDomain(domainId)
                : relationTypeMapper.listByDomains(scope);
        for (RelationType r : rels) {
            relMap.put(r.getId(), r);
        }
        List<OntInstance> instances = scope.size() == 1
                ? instanceMapper.list(domainId, null)
                : instanceMapper.listByDomains(scope, null);
        if (instances.isEmpty()) {
            return out;
        }
        List<OntEdge> edges = scope.size() == 1
                ? edgeMapper.listByDomain(domainId)
                : edgeMapper.listByDomains(scope);

        String q = question.trim();
        String qLower = q.toLowerCase(Locale.ROOT);
        Set<String> qTerms = terms(q);

        Map<Long, Map<String, Object>> propsMap = new HashMap<>();
        Map<Long, Double> scores = new HashMap<>();
        List<OntInstance> strongSeeds = new ArrayList<>();
        for (OntInstance inst : instances) {
            Map<String, Object> props = parseProps(inst.getPropsJson());
            propsMap.put(inst.getId(), props);
            double s = 0;
            String name = inst.getName() == null ? "" : inst.getName();
            String nameLower = name.toLowerCase(Locale.ROOT);
            if (name.length() >= 2 && q.contains(name)) {
                s += 12;
                strongSeeds.add(inst);
            }
            for (String t : qTerms) {
                if (nameLower.contains(t)) {
                    s += 3;
                }
            }
            for (Map.Entry<String, Object> en : props.entrySet()) {
                String key = en.getKey() == null ? "" : en.getKey();
                String val = en.getValue() == null ? "" : String.valueOf(en.getValue()).trim();
                if (val.isEmpty()) {
                    continue;
                }
                if (val.length() <= 6 && q.contains(val)) {
                    s += val.length() == 1 ? 2 : 3;
                }
                if (!key.isEmpty() && q.contains(key) && q.contains(val)) {
                    s += 4;
                }
                if (val.length() >= 2) {
                    String valLower = val.toLowerCase(Locale.ROOT);
                    for (String t : qTerms) {
                        if (valLower.contains(t)) {
                            s += 1;
                        }
                    }
                }
            }
            scores.put(inst.getId(), s);
        }

        List<OntInstance> ranked = new ArrayList<>(instances);
        ranked.sort((a, b) -> {
            int c = Double.compare(scores.getOrDefault(b.getId(), 0.0), scores.getOrDefault(a.getId(), 0.0));
            return c != 0 ? c : Long.compare(a.getId(), b.getId());
        });

        /* 种子选择：优先完整实体名命中（问题里点名的实体），其次追问提示里点名的实体；
         * 都没有时按关键词得分取少量种子。种子只占部分预算，其余留给沿边扩展，
         * 这样「某风险有哪些应对措施、依据哪些制度」才能把控制措施与制度一起带进上下文。 */
        LinkedHashSet<Long> picked = new LinkedHashSet<>();
        int seedCap = Math.max(1, limit / 2);
        List<OntInstance> seeds = strongSeeds;
        if (seeds.isEmpty() && hint != null && !hint.isBlank()) {
            for (OntInstance inst : instances) {
                String name = inst.getName() == null ? "" : inst.getName();
                if (name.length() >= 2 && hint.contains(name)) {
                    seeds.add(inst);
                }
            }
            seeds.sort((a, b) -> {
                int ln = Integer.compare(b.getName() == null ? 0 : b.getName().length(),
                        a.getName() == null ? 0 : a.getName().length());
                return ln != 0 ? ln : Double.compare(scores.getOrDefault(b.getId(), 0.0), scores.getOrDefault(a.getId(), 0.0));
            });
        }
        if (!seeds.isEmpty()) {
            for (OntInstance inst : seeds) {
                if (picked.size() >= seedCap) {
                    break;
                }
                picked.add(inst.getId());
            }
        } else {
            int weakCap = Math.max(1, limit / 3);
            for (OntInstance inst : ranked) {
                if (picked.size() >= weakCap) {
                    break;
                }
                if (scores.getOrDefault(inst.getId(), 0.0) > 0) {
                    picked.add(inst.getId());
                }
            }
        }
        if (picked.isEmpty()) {
            for (ObjectType t : types) {
                String n = t.getName() == null ? "" : t.getName();
                String c = t.getCode() == null ? "" : t.getCode();
                boolean mentioned = (n.length() >= 2 && q.contains(n))
                        || (c.length() >= 2 && qLower.contains(c.toLowerCase(Locale.ROOT)));
                if (!mentioned) {
                    continue;
                }
                for (OntInstance inst : instances) {
                    if (Objects.equals(inst.getObjectTypeId(), t.getId()) && picked.size() < limit) {
                        picked.add(inst.getId());
                    }
                }
            }
        }
        if (picked.isEmpty()) {
            return out;
        }

        // 沿边扩展相邻实体（一跳、多跳），便于回答「…有哪些应对措施 / 依据哪些制度」
        Map<Long, List<Long>> adj = new HashMap<>();
        for (OntEdge e : edges) {
            adj.computeIfAbsent(e.getSrcInstanceId(), k -> new ArrayList<>()).add(e.getDstInstanceId());
            adj.computeIfAbsent(e.getDstInstanceId(), k -> new ArrayList<>()).add(e.getSrcInstanceId());
        }
        List<Long> frontier = new ArrayList<>(picked);
        while (picked.size() < limit && !frontier.isEmpty()) {
            List<Long> next = new ArrayList<>();
            for (Long id : frontier) {
                for (Long nb : adj.getOrDefault(id, List.of())) {
                    if (picked.size() >= limit) {
                        break;
                    }
                    if (picked.add(nb)) {
                        next.add(nb);
                    }
                }
            }
            frontier = next;
        }
        // 预算未用完时，用关键词得分靠前的其余实例补足
        for (OntInstance inst : ranked) {
            if (picked.size() >= limit) {
                break;
            }
            if (scores.getOrDefault(inst.getId(), 0.0) > 0) {
                picked.add(inst.getId());
            }
        }

        Map<Long, OntInstance> instById = new HashMap<>();
        for (OntInstance i : instances) {
            instById.put(i.getId(), i);
        }
        List<OntInstanceFact> factInstances = new ArrayList<>();
        for (Long id : picked) {
            OntInstance inst = instById.get(id);
            if (inst == null) {
                continue;
            }
            ObjectType t = typeMap.get(inst.getObjectTypeId());
            OntInstanceFact f = new OntInstanceFact();
            f.setId(inst.getId());
            f.setName(inst.getName());
            f.setTypeCode(t == null ? null : t.getCode());
            f.setTypeName(t == null ? "未分类" : t.getName());
            f.setProps(propsMap.getOrDefault(inst.getId(), Map.of()));
            f.setDomainName(scopeNameOf(scope, inst.getDomainId(), out.getDomainName()));
            factInstances.add(f);
        }
        List<OntEdgeFact> factEdges = new ArrayList<>();
        for (OntEdge e : edges) {
            if (!picked.contains(e.getSrcInstanceId()) || !picked.contains(e.getDstInstanceId())) {
                continue;
            }
            if (factEdges.size() >= MAX_EDGES) {
                break;
            }
            OntInstance s = instById.get(e.getSrcInstanceId());
            OntInstance d = instById.get(e.getDstInstanceId());
            if (s == null || d == null) {
                continue;
            }
            RelationType rt = relMap.get(e.getRelationTypeId());
            ObjectType st = typeMap.get(s.getObjectTypeId());
            ObjectType dt = typeMap.get(d.getObjectTypeId());
            OntEdgeFact f = new OntEdgeFact();
            f.setRelationCode(rt == null ? null : rt.getCode());
            f.setRelationName(rt == null ? "关联" : rt.getName());
            f.setSrcName(s.getName());
            f.setSrcTypeName(st == null ? "未分类" : st.getName());
            f.setDstName(d.getName());
            f.setDstTypeName(dt == null ? "未分类" : dt.getName());
            factEdges.add(f);
        }
        out.setInstances(factInstances);
        out.setEdges(factEdges);
        return out;
    }

    private Map<String, Object> parseProps(String json) {
        if (json == null || json.isBlank() || "{}".equals(json.trim())) {
            return Map.of();
        }
        try {
            LinkedHashMap<String, Object> m = om.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {});
            return m == null ? Map.of() : m;
        } catch (Exception e) {
            return Map.of();
        }
    }

    /** 问题分词：中文按 bigram（过滤常用问句二元组），英文/数字按词（长度>=2） */
    private Set<String> terms(String q) {
        Set<String> out = new LinkedHashSet<>();
        StringBuilder cjk = new StringBuilder();
        StringBuilder other = new StringBuilder();
        for (char ch : q.toLowerCase(Locale.ROOT).toCharArray()) {
            if (ch >= 0x4e00 && ch <= 0x9fff) {
                flushOther(out, other);
                cjk.append(ch);
            } else if (Character.isLetterOrDigit(ch)) {
                flushCjk(out, cjk);
                other.append(ch);
            } else {
                flushCjk(out, cjk);
                flushOther(out, other);
            }
        }
        flushCjk(out, cjk);
        flushOther(out, other);
        return out;
    }

    private static void flushCjk(Set<String> out, StringBuilder sb) {
        if (sb.length() == 0) {
            return;
        }
        String run = sb.toString();
        sb.setLength(0);
        if (run.length() < 2) {
            return;
        }
        for (int i = 0; i + 2 <= run.length(); i++) {
            String bg = run.substring(i, i + 2);
            if (!STOP.contains(bg)) {
                out.add(bg);
            }
        }
    }

    private static void flushOther(Set<String> out, StringBuilder sb) {
        if (sb.length() == 0) {
            return;
        }
        String token = sb.toString();
        sb.setLength(0);
        if (token.length() >= 2) {
            out.add(token);
        }
    }
}
