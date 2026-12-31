package com.aiplatform.ontology.controller;

import com.aiplatform.auth.RequirePerm;
import com.aiplatform.common.ApiResponse;
import com.aiplatform.ontology.dto.*;
import com.aiplatform.ontology.entity.OntSyncLog;
import com.aiplatform.ontology.service.OntologyDatasourceService;
import com.aiplatform.ontology.service.OntologyMappingService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 本体数据源与 SQL 映射（A 方案）：
 * 数据源 CRUD + 测试连接，映射 CRUD + 手动同步 + 同步日志。
 * 权限沿用 ontology:view（读）/ ontology:edit（写、测试、同步）。
 */
@RestController
@RequestMapping("/api/ontology")
@RequiredArgsConstructor
@RequirePerm("ontology:view")
public class OntologyDatasourceController {

    private final OntologyDatasourceService datasourceService;
    private final OntologyMappingService mappingService;

    // ---------- 数据源 ----------

    @GetMapping("/datasources")
    public ApiResponse<List<DatasourceVO>> listDatasources() {
        return ApiResponse.ok(datasourceService.list());
    }

    @RequirePerm("ontology:edit")
    @PostMapping("/datasources")
    public ApiResponse<DatasourceVO> createDatasource(@RequestBody DatasourceReq req) {
        return ApiResponse.ok(datasourceService.create(req));
    }

    @RequirePerm("ontology:edit")
    @PutMapping("/datasources/{id}")
    public ApiResponse<DatasourceVO> updateDatasource(@PathVariable Long id, @RequestBody DatasourceReq req) {
        return ApiResponse.ok(datasourceService.update(id, req));
    }

    @RequirePerm("ontology:edit")
    @DeleteMapping("/datasources/{id}")
    public ApiResponse<Void> deleteDatasource(@PathVariable Long id) {
        datasourceService.delete(id);
        return ApiResponse.ok();
    }

    @RequirePerm("ontology:edit")
    @PostMapping("/datasources/test")
    public ApiResponse<Map<String, Object>> testDatasource(@RequestBody DatasourceTestReq req) {
        return ApiResponse.ok(datasourceService.test(req));
    }

    // ---------- 映射 ----------

    @GetMapping("/mappings")
    public ApiResponse<List<MappingVO>> listMappings(@RequestParam Long domainId) {
        return ApiResponse.ok(mappingService.listByDomain(domainId));
    }

    @RequirePerm("ontology:edit")
    @PostMapping("/mappings")
    public ApiResponse<MappingVO> createMapping(@RequestBody MappingReq req) {
        return ApiResponse.ok(mappingService.create(req));
    }

    @RequirePerm("ontology:edit")
    @PutMapping("/mappings/{id}")
    public ApiResponse<MappingVO> updateMapping(@PathVariable Long id, @RequestBody MappingReq req) {
        return ApiResponse.ok(mappingService.update(id, req));
    }

    @RequirePerm("ontology:edit")
    @DeleteMapping("/mappings/{id}")
    public ApiResponse<Void> deleteMapping(@PathVariable Long id) {
        mappingService.delete(id);
        return ApiResponse.ok();
    }

    @RequirePerm("ontology:edit")
    @PostMapping("/mappings/{id}/sync")
    public ApiResponse<SyncResultVO> syncMapping(@PathVariable Long id) {
        return ApiResponse.ok(mappingService.sync(id));
    }

    @GetMapping("/mappings/{id}/logs")
    public ApiResponse<List<OntSyncLog>> mappingLogs(@PathVariable Long id,
                                                     @RequestParam(defaultValue = "20") int limit) {
        return ApiResponse.ok(mappingService.logs(id, limit));
    }
}
