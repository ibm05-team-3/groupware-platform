package com.goodlifecoder.groupware.hr.orgchart;

import com.goodlifecoder.groupware.hr.common.dto.BatchSaveRequest;
import com.goodlifecoder.groupware.hr.common.security.RequirePermission;
import com.goodlifecoder.groupware.hr.orgchart.dto.OrgChartItemRequest;
import com.goodlifecoder.groupware.hr.orgchart.dto.OrgChartItemResponse;
import com.goodlifecoder.groupware.hr.orgchart.dto.OrgChartRequest;
import com.goodlifecoder.groupware.hr.orgchart.dto.OrgChartResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 조직도 화면: 개정판 목록 + 부서 트리 + 확정/확정취소/복사 */
@RestController
@RequestMapping("/hr")
@RequiredArgsConstructor
public class OrgChartController {

    private final OrgChartService orgChartService;

    @GetMapping("/org-charts")
    @RequirePermission("hr:listOrgCharts")
    public List<OrgChartResponse> list(@RequestParam(name = "keyword", required = false) String keyword) {
        return orgChartService.list(keyword);
    }

    @GetMapping("/org-charts/{orgChartId}/items")
    @RequirePermission("hr:listOrgChartItems")
    public List<OrgChartItemResponse> items(@PathVariable("orgChartId") Long orgChartId) {
        return orgChartService.items(orgChartId);
    }

    @PostMapping("/org-charts/batch")
    @RequirePermission("hr:saveOrgCharts")
    public List<OrgChartResponse> save(@Valid @RequestBody BatchSaveRequest<OrgChartRequest> request) {
        return orgChartService.save(request);
    }

    /** 트리 전체 교체 (미확정만) */
    @PutMapping("/org-charts/{orgChartId}/items")
    @RequirePermission("hr:saveOrgChartItems")
    public List<OrgChartItemResponse> saveItems(@PathVariable("orgChartId") Long orgChartId,
                                                @Valid @RequestBody List<@Valid OrgChartItemRequest> items) {
        return orgChartService.saveItems(orgChartId, items);
    }

    /** 조직도복사: 확정된 조직도(sourceId)의 트리로 이 미확정 조직도의 트리를 바꾼다 */
    @PostMapping("/org-charts/{orgChartId}/copy")
    @RequirePermission("hr:copyOrgChart")
    public List<OrgChartItemResponse> copy(@PathVariable("orgChartId") Long orgChartId,
                                           @RequestParam("sourceId") Long sourceId) {
        return orgChartService.copyFrom(orgChartId, sourceId);
    }

    @PostMapping("/org-charts/{orgChartId}/confirmation")
    @RequirePermission("hr:confirmOrgChart")
    public OrgChartResponse confirm(@PathVariable("orgChartId") Long orgChartId) {
        return orgChartService.confirm(orgChartId);
    }

    @DeleteMapping("/org-charts/{orgChartId}/confirmation")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission("hr:cancelOrgChartConfirmation")
    public void cancelConfirm(@PathVariable("orgChartId") Long orgChartId) {
        orgChartService.cancelConfirm(orgChartId);
    }
}
