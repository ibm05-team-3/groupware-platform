package com.goodlifecoder.groupware.hr.grade;

import com.goodlifecoder.groupware.hr.common.dto.BatchSaveRequest;
import com.goodlifecoder.groupware.hr.common.dto.UseYnFilter;
import com.goodlifecoder.groupware.hr.common.exception.BusinessException;
import com.goodlifecoder.groupware.hr.common.exception.NotFoundException;
import com.goodlifecoder.groupware.hr.common.tenant.TenantContext;
import com.goodlifecoder.groupware.hr.common.util.Keyword;
import com.goodlifecoder.groupware.hr.employee.EmployeeRepository;
import com.goodlifecoder.groupware.hr.employee.EmployeeStatus;
import com.goodlifecoder.groupware.hr.grade.dto.GradeRequest;
import com.goodlifecoder.groupware.hr.grade.dto.GradeResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * 직급코드 화면. 조회 + 그리드 일괄저장.
 * 저장 순서: 행삭제(물리삭제) → 수정 → 추가. 앞에서 지운 코드를 뒤 행이 쓸 수 있게 하려는 순서.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class GradeService {

    private final GradeRepository gradeRepository;
    private final EmployeeRepository employeeRepository;

    public List<GradeResponse> list(UseYnFilter useYn, String keyword) {
        UUID tenantId = TenantContext.getTenantId();
        return gradeRepository.findAllByTenantIdOrderBySortOrderAscCodeAsc(tenantId).stream()
                .filter(grade -> useYn.matches(grade.isUseYn()))
                .filter(grade -> Keyword.matches(keyword, grade.getCode(), grade.getName()))
                .map(GradeResponse::from)
                .toList();
    }

    public GradeResponse get(Long gradeId) {
        UUID tenantId = TenantContext.getTenantId();
        return gradeRepository.findByIdAndTenantId(gradeId, tenantId)
                .map(GradeResponse::from)
                .orElseThrow(() -> notFound(gradeId));
    }

    /** 저장만 한다 (응답 본문 없음). 화면이 현재 조회 조건으로 다시 조회하므로 여기서 목록을 또 읽지 않는다 */
    @Transactional
    public void save(BatchSaveRequest<GradeRequest> request) {
        UUID tenantId = TenantContext.getTenantId();
        for (Long id : request.deletedIdsOrEmpty()) {
            Grade grade = find(tenantId, id);
            checkNotInUse(tenantId, grade);
            gradeRepository.delete(grade);
        }
        // DELETE 를 먼저 DB 에 보낸다 (Hibernate 는 INSERT 를 먼저 보내서, 지운 코드로 새 행을 만들면 유니크에 걸림)
        gradeRepository.flush();
        for (GradeRequest row : request.rowsOrEmpty()) {
            if (row.id() != null) {
                update(tenantId, row);
            }
        }
        for (GradeRequest row : request.rowsOrEmpty()) {
            if (row.id() == null) {
                create(tenantId, row);
            }
        }
    }

    private void create(UUID tenantId, GradeRequest row) {
        if (gradeRepository.existsByTenantIdAndCode(tenantId, row.code())) {
            throw duplicatedCode(row.code());
        }
        gradeRepository.save(Grade.create(tenantId, row.code(), row.name(), row.nameEn(),
                row.promotion(), row.sortOrderOrDefault(), row.remark(), row.useYn()));
    }

    private void update(UUID tenantId, GradeRequest row) {
        Grade grade = find(tenantId, row.id());
        if (gradeRepository.existsByTenantIdAndCodeAndIdNot(tenantId, row.code(), grade.getId())) {
            throw duplicatedCode(row.code());
        }
        // 사용 → 미사용 으로 바꾸는 것도 삭제와 같으므로 같은 검사를 한다
        if (grade.isUseYn() && !row.useYn()) {
            checkNotInUse(tenantId, grade);
        }
        grade.update(row.code(), row.name(), row.nameEn(), row.promotion(),
                row.sortOrderOrDefault(), row.remark(), row.useYn());
    }

    /** 재직·휴직 중인 직원이 이 직급이면 사용 중지할 수 없다 (퇴사자는 이력으로만 남으므로 허용) */
    private void checkNotInUse(UUID tenantId, Grade grade) {
        if (employeeRepository.existsByTenantIdAndGradeIdAndStatusNot(tenantId, grade.getId(), EmployeeStatus.RESIGNED)) {
            throw new BusinessException("이 직급의 직원이 있어 삭제·사용 중지할 수 없습니다: " + grade.getName());
        }
    }

    private Grade find(UUID tenantId, Long gradeId) {
        return gradeRepository.findByIdAndTenantId(gradeId, tenantId).orElseThrow(() -> notFound(gradeId));
    }

    private static NotFoundException notFound(Long gradeId) {
        return new NotFoundException("직급을 찾을 수 없습니다. id=" + gradeId);
    }

    private static BusinessException duplicatedCode(String code) {
        return new BusinessException("이미 사용 중인 직급코드입니다 (미사용 직급 포함): " + code);
    }
}
