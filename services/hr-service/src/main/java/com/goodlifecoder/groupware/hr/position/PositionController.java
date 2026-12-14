package com.goodlifecoder.groupware.hr.position;

import com.goodlifecoder.groupware.hr.common.dto.BatchSaveRequest;
import com.goodlifecoder.groupware.hr.common.dto.UseYnFilter;
import com.goodlifecoder.groupware.hr.common.security.RequirePermission;
import com.goodlifecoder.groupware.hr.position.dto.PositionRequest;
import com.goodlifecoder.groupware.hr.position.dto.PositionResponse;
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

/** 직위코드 화면: 조회(사용여부·코드/명) + 그리드 일괄저장 */
@RestController
@RequestMapping("/hr")
@RequiredArgsConstructor
public class PositionController {

    private final PositionService positionService;

    @GetMapping("/positions")
    @RequirePermission("hr:listPositions")
    public List<PositionResponse> list(@RequestParam(name = "useYn", defaultValue = "Y") UseYnFilter useYn,
                                       @RequestParam(name = "keyword", required = false) String keyword) {
        return positionService.list(useYn, keyword);
    }

    @GetMapping("/positions/{positionId}")
    @RequirePermission("hr:getPosition")
    public PositionResponse get(@PathVariable("positionId") Long positionId) {
        return positionService.get(positionId);
    }

    @PostMapping("/positions/batch")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission("hr:savePositions")
    public void save(@Valid @RequestBody BatchSaveRequest<PositionRequest> request) {
        positionService.save(request);
    }
}
