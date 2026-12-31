package com.aiplatform.ontology.service;

import com.aiplatform.auth.LoginUser;
import com.aiplatform.auth.UserContext;
import com.aiplatform.common.BizException;
import com.aiplatform.ontology.dto.DatasourceReq;
import com.aiplatform.ontology.dto.DatasourceTestReq;
import com.aiplatform.ontology.dto.DatasourceVO;
import com.aiplatform.ontology.entity.OntDatasource;
import com.aiplatform.ontology.mapper.OntDatasourceMapper;
import com.aiplatform.ontology.mapper.OntMappingMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/** 本体数据源（A 方案）：CRUD + 连通测试；密码 AES-GCM 加密落库，接口只返回 hasPassword */
@Slf4j
@Service
@RequiredArgsConstructor
public class OntologyDatasourceService {

    private final OntDatasourceMapper mapper;
    private final OntMappingMapper mappingMapper;
    private final DsCrypto crypto;

    public List<DatasourceVO> list() {
        List<DatasourceVO> out = new ArrayList<>();
        for (OntDatasource ds : mapper.list()) {
            out.add(toVO(ds));
        }
        return out;
    }

    @Transactional
    public DatasourceVO create(DatasourceReq req) {
        LoginUser cur = UserContext.require();
        if (!StringUtils.hasText(req.getCode()) || !StringUtils.hasText(req.getName())) {
            throw new BizException("数据源编码和名称必填");
        }
        String url = normalizeUrl(req.getJdbcUrl());
        if (!StringUtils.hasText(req.getUsername())) throw new BizException("用户名必填");

        OntDatasource ds = new OntDatasource();
        ds.setCode(req.getCode().trim());
        ds.setName(req.getName().trim());
        ds.setDbType("mysql");
        ds.setJdbcUrl(url);
        ds.setUsername(req.getUsername().trim());
        ds.setPasswordEnc(crypto.encrypt(req.getPassword()));
        ds.setStatus(req.getStatus() == null ? 1 : req.getStatus());
        ds.setCreatedBy(cur.getUserId());
        mapper.insert(ds);
        return toVO(mapper.get(ds.getId()));
    }

    @Transactional
    public DatasourceVO update(Long id, DatasourceReq req) {
        OntDatasource old = mapper.get(id);
        if (old == null) throw new BizException("数据源不存在");
        if (!StringUtils.hasText(req.getName())) throw new BizException("数据源名称必填");
        old.setName(req.getName().trim());
        old.setJdbcUrl(normalizeUrl(req.getJdbcUrl()));
        if (!StringUtils.hasText(req.getUsername())) throw new BizException("用户名必填");
        old.setUsername(req.getUsername().trim());
        if (StringUtils.hasText(req.getPassword())) {
            old.setPasswordEnc(crypto.encrypt(req.getPassword()));
        }
        if (req.getStatus() != null) old.setStatus(req.getStatus());
        mapper.update(old);
        return toVO(mapper.get(id));
    }

    @Transactional
    public void delete(Long id) {
        OntDatasource old = mapper.get(id);
        if (old == null) return;
        int cnt = mappingMapper.countByDatasource(id);
        if (cnt > 0) {
            throw new BizException("该数据源下还有 " + cnt + " 个映射，请先删除映射");
        }
        mapper.delete(id);
    }

    /** 测试连接：表单字段留空且带 id 时沿用库里保存的值；失败返回 {ok:false, message} 不抛异常 */
    public Map<String, Object> test(DatasourceTestReq req) {
        OntDatasource ds = req.getId() == null ? null : mapper.get(req.getId());
        if (req.getId() != null && ds == null) throw new BizException("数据源不存在");
        String url = StringUtils.hasText(req.getJdbcUrl()) ? req.getJdbcUrl().trim()
                : (ds != null ? ds.getJdbcUrl() : null);
        validateUrl(url);
        String username = StringUtils.hasText(req.getUsername()) ? req.getUsername().trim()
                : (ds != null ? ds.getUsername() : "");
        String password;
        if (StringUtils.hasText(req.getPassword())) {
            password = req.getPassword();
        } else if (ds != null) {
            password = crypto.decrypt(ds.getPasswordEnc());
        } else {
            password = "";
        }

        long t0 = System.currentTimeMillis();
        Map<String, Object> res = new LinkedHashMap<>();
        try (Connection conn = openConnection(url, username, password)) {
            String catalog;
            try {
                catalog = conn.getCatalog();
            } catch (Exception ignore) {
                catalog = null;
            }
            try (Statement st = conn.createStatement()) {
                st.setQueryTimeout(5);
                st.execute("SELECT 1");
            }
            res.put("ok", true);
            res.put("latencyMs", System.currentTimeMillis() - t0);
            if (catalog != null) res.put("database", catalog);
            return res;
        } catch (Exception e) {
            log.warn("datasource test failed: {}", e.getMessage());
            res.put("ok", false);
            res.put("latencyMs", System.currentTimeMillis() - t0);
            res.put("message", rootMsg(e));
            return res;
        }
    }

    public Connection openConnection(OntDatasource ds) throws SQLException {
        return openConnection(ds.getJdbcUrl(), ds.getUsername(), crypto.decrypt(ds.getPasswordEnc()));
    }

    public Connection openConnection(String jdbcUrl, String username, String password) throws SQLException {
        Properties p = new Properties();
        p.setProperty("user", username == null ? "" : username);
        p.setProperty("password", password == null ? "" : password);
        p.setProperty("connectTimeout", "5000");
        p.setProperty("socketTimeout", "30000");
        return DriverManager.getConnection(jdbcUrl, p);
    }

    private String normalizeUrl(String raw) {
        if (!StringUtils.hasText(raw)) throw new BizException("JDBC URL 必填");
        String url = raw.trim();
        validateUrl(url);
        return url;
    }

    private void validateUrl(String url) {
        if (!StringUtils.hasText(url)) throw new BizException("JDBC URL 必填");
        String u = url.trim().toLowerCase();
        if (!u.startsWith("jdbc:mysql://")) {
            throw new BizException("目前只支持 MySQL 数据源，JDBC URL 需以 jdbc:mysql:// 开头");
        }
    }

    private DatasourceVO toVO(OntDatasource ds) {
        DatasourceVO vo = new DatasourceVO();
        vo.setId(ds.getId());
        vo.setCode(ds.getCode());
        vo.setName(ds.getName());
        vo.setDbType(ds.getDbType());
        vo.setJdbcUrl(ds.getJdbcUrl());
        vo.setUsername(ds.getUsername());
        vo.setHasPassword(StringUtils.hasText(ds.getPasswordEnc()));
        vo.setStatus(ds.getStatus());
        vo.setMappingCount(mappingMapper.countByDatasource(ds.getId()));
        vo.setCreatedAt(ds.getCreatedAt());
        vo.setUpdatedAt(ds.getUpdatedAt());
        return vo;
    }

    static String rootMsg(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        String m = t.getMessage();
        if (m == null || m.isBlank()) m = t.getClass().getSimpleName();
        return m.length() > 500 ? m.substring(0, 500) : m;
    }
}
