package com.goodlifecoder.groupware.hr.commoncode;

import com.goodlifecoder.groupware.hr.common.dto.BatchSaveRequest;
import com.goodlifecoder.groupware.hr.common.dto.UseYnFilter;
import com.goodlifecoder.groupware.hr.common.security.RequirePermission;
import com.goodlifecoder.groupware.hr.commoncode.dto.CommonCodeGroupRequest;
import com.goodlifecoder.groupware.hr.commoncode.dto.CommonCodeGroupResponse;
import com.goodlifecoder.groupware.hr.commoncode.dto.CommonCodeRequest;
import com.goodlifecoder.groupware.hr.commoncode.dto.CommonCodeResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/hr")
@RequiredArgsConstructor
public class CommonCodeController {

    private final CommonCodeService commonCodeService;

    @GetMapping("/common-code-groups")
    @RequirePermission("hr:listCommonCodeGroups")
    public List<CommonCodeGroupResponse> listGroups(@RequestParam(name = "useYn", defaultValue = "ALL") UseYnFilter useYn,
                                                    @RequestParam(name = "keyword", required = false) String keyword) {
        return commonCodeService.listGroups(useYn, keyword);
    }

    /** 예) /hr/common-codes?groupCodes=APPOINTMENT_TYPE,WORK_LOCATION */
    @GetMapping("/common-codes")
    @RequirePermission("hr:listCommonCodes")
    public List<CommonCodeResponse> listCodes(@RequestParam("groupCodes") List<String> groupCodes,
                                              @RequestParam(name = "useYn", defaultValue = "Y") UseYnFilter useYn) {
        return commonCodeService.listCodes(groupCodes, useYn);
    }

    @PostMapping("/common-code-groups/batch")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission("hr:saveCommonCodeGroups")
    public void saveGroups(@Valid @RequestBody BatchSaveRequest<CommonCodeGroupRequest> request) {
        commonCodeService.saveGroups(request);
    }

    @PostMapping("/common-code-groups/{groupCode}/codes/batch")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission("hr:saveCommonCodes")
    public void saveCodes(@PathVariable("groupCode") String groupCode,
                          @Valid @RequestBody BatchSaveRequest<CommonCodeRequest> request) {
        commonCodeService.saveCodes(groupCode, request);
    }
}
