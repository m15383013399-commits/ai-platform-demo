package com.aiplatform.observe.controller;

import com.aiplatform.auth.RequirePerm;
import com.aiplatform.common.ApiResponse;
import com.aiplatform.common.BizException;
import com.aiplatform.observe.entity.TraceRun;
import com.aiplatform.observe.entity.TraceSpan;
import com.aiplatform.observe.service.TraceService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** M5 运行追踪：请求列表 / span 时间线 / 统计 / 过期清理 */
@RestController
@RequestMapping("/api/observe")
@RequiredArgsConstructor
@RequirePerm("observe:view")
public class ObserveController {

    private final TraceService traceService;

    @GetMapping("/traces")
    public ApiResponse<List<TraceRun>> traces(@RequestParam(required = false) String scene,
                                              @RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.ok(traceService.list(scene, limit));
    }

    @GetMapping("/traces/{traceId}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable String traceId) {
        TraceRun run = traceService.detail(traceId);
        if (run == null) {
            throw new BizException("追踪记录不存在");
        }
        List<TraceSpan> spans = traceService.spans(traceId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("run", run);
        data.put("spans", spans);
        return ApiResponse.ok(data);
    }

    @GetMapping("/stats")
    public ApiResponse<Map<String, Object>> stats() {
        return ApiResponse.ok(traceService.stats());
    }

    /** 清理过期追踪（保留天数默认 30，需 eval:edit 权限） */
    @RequirePerm("eval:edit")
    @DeleteMapping("/traces")
    public ApiResponse<Map<String, Object>> cleanup(@RequestParam(defaultValue = "30") int days) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("deleted", traceService.cleanup(days));
        data.put("days", days);
        return ApiResponse.ok(data);
    }
}
