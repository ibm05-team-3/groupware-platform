package com.goodlifecoder.groupware.hr.grade;

import com.goodlifecoder.groupware.hr.common.dto.BatchSaveRequest;
import com.goodlifecoder.groupware.hr.common.dto.UseYnFilter;
import com.goodlifecoder.groupware.hr.common.security.RequirePermission;
import com.goodlifecoder.groupware.hr.grade.dto.GradeRequest;
import com.goodlifecoder.groupware.hr.grade.dto.GradeResponse;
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

/** 직급코드 화면: 조회(사용여부·코드/명) + 그리드 일괄저장 */
@RestController
@RequestMapping("/hr")
@RequiredArgsConstructor
public class GradeController {

    private final GradeService gradeService;

    /** useYn 기본값 Y: 다른 화면의 선택 목록은 사용 중인 것만 필요하므로 */
    @GetMapping("/grades")
    @RequirePermission("hr:listGrades")
    public List<GradeResponse> list(@RequestParam(name = "useYn", defaultValue = "Y") UseYnFilter useYn,
                                    @RequestParam(name = "keyword", required = false) String keyword) {
        return gradeService.list(useYn, keyword);
    }

    @GetMapping("/grades/{gradeId}")
    @RequirePermission("hr:getGrade")
    public GradeResponse get(@PathVariable("gradeId") Long gradeId) {
        return gradeService.get(gradeId);
    }

    @PostMapping("/grades/batch")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission("hr:saveGrades")
    public void save(@Valid @RequestBody BatchSaveRequest<GradeRequest> request) {
        gradeService.save(request);
    }
}
