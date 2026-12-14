package com.goodlifecoder.groupware.hr.job;

import com.goodlifecoder.groupware.hr.common.dto.BatchSaveRequest;
import com.goodlifecoder.groupware.hr.common.dto.UseYnFilter;
import com.goodlifecoder.groupware.hr.common.security.RequirePermission;
import com.goodlifecoder.groupware.hr.job.dto.JobRequest;
import com.goodlifecoder.groupware.hr.job.dto.JobResponse;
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

/** 직무코드 화면: 조회(사용여부·코드/명) + 그리드 일괄저장 */
@RestController
@RequestMapping("/hr")
@RequiredArgsConstructor
public class JobController {

    private final JobService jobService;

    @GetMapping("/jobs")
    @RequirePermission("hr:listJobs")
    public List<JobResponse> list(@RequestParam(name = "useYn", defaultValue = "Y") UseYnFilter useYn,
                                  @RequestParam(name = "keyword", required = false) String keyword) {
        return jobService.list(useYn, keyword);
    }

    @GetMapping("/jobs/{jobId}")
    @RequirePermission("hr:getJob")
    public JobResponse get(@PathVariable("jobId") Long jobId) {
        return jobService.get(jobId);
    }

    @PostMapping("/jobs/batch")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission("hr:saveJobs")
    public void save(@Valid @RequestBody BatchSaveRequest<JobRequest> request) {
        jobService.save(request);
    }
}
