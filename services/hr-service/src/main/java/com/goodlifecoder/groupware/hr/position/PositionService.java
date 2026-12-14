package com.goodlifecoder.groupware.hr.position;

import com.goodlifecoder.groupware.hr.common.dto.BatchSaveRequest;
import com.goodlifecoder.groupware.hr.common.dto.UseYnFilter;
import com.goodlifecoder.groupware.hr.common.exception.BusinessException;
import com.goodlifecoder.groupware.hr.common.exception.NotFoundException;
import com.goodlifecoder.groupware.hr.common.tenant.TenantContext;
import com.goodlifecoder.groupware.hr.common.util.Keyword;
import com.goodlifecoder.groupware.hr.employee.EmployeeAssignmentRepository;
import com.goodlifecoder.groupware.hr.position.dto.PositionRequest;
import com.goodlifecoder.groupware.hr.position.dto.PositionResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** 직위코드 화면. 조회 + 그리드 일괄저장 (행삭제 → 수정 → 추가 순서) */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PositionService {

    private final PositionRepository positionRepository;
    private final EmployeeAssignmentRepository employeeAssignmentRepository;

    public List<PositionResponse> list(UseYnFilter useYn, String keyword) {
        UUID tenantId = TenantContext.getTenantId();
        return positionRepository.findAllByTenantIdOrderBySortOrderAscCodeAsc(tenantId).stream()
                .filter(position -> useYn.matches(position.isUseYn()))
                .filter(position -> Keyword.matches(keyword, position.getCode(), position.getName()))
                .map(PositionResponse::from)
                .toList();
    }

    public PositionResponse get(Long positionId) {
        UUID tenantId = TenantContext.getTenantId();
        return positionRepository.findByIdAndTenantId(positionId, tenantId)
                .map(PositionResponse::from)
                .orElseThrow(() -> notFound(positionId));
    }

    @Transactional
    public void save(BatchSaveRequest<PositionRequest> request) {
        UUID tenantId = TenantContext.getTenantId();
        for (Long id : request.deletedIdsOrEmpty()) {
            Position position = find(tenantId, id);
            checkNotInUse(tenantId, position);
            positionRepository.delete(position);
        }
        positionRepository.flush(); // DELETE 를 INSERT 보다 먼저 보내 지운 코드를 같은 요청에서 다시 쓸 수 있게
        for (PositionRequest row : request.rowsOrEmpty()) {
            if (row.id() != null) {
                Position position = find(tenantId, row.id());
                if (positionRepository.existsByTenantIdAndCodeAndIdNot(tenantId, row.code(), position.getId())) {
                    throw duplicatedCode(row.code());
                }
                if (position.isUseYn() && !row.useYn()) {
                    checkNotInUse(tenantId, position);
                }
                position.update(row.code(), row.name(), row.nameEn(), row.sortOrderOrDefault(), row.remark(), row.useYn());
            }
        }
        for (PositionRequest row : request.rowsOrEmpty()) {
            if (row.id() == null) {
                if (positionRepository.existsByTenantIdAndCode(tenantId, row.code())) {
                    throw duplicatedCode(row.code());
                }
                positionRepository.save(Position.create(tenantId, row.code(), row.name(), row.nameEn(),
                        row.sortOrderOrDefault(), row.remark(), row.useYn()));
            }
        }
    }

    /** 현재 이 직위로 근무 중인 소속이 있으면 사용 중지할 수 없다 */
    private void checkNotInUse(UUID tenantId, Position position) {
        if (employeeAssignmentRepository.existsByTenantIdAndPositionIdAndEndDateIsNull(tenantId, position.getId())) {
            throw new BusinessException("현재 이 직위로 근무 중인 직원이 있어 삭제·사용 중지할 수 없습니다: " + position.getName());
        }
    }

    private Position find(UUID tenantId, Long positionId) {
        return positionRepository.findByIdAndTenantId(positionId, tenantId).orElseThrow(() -> notFound(positionId));
    }

    private static NotFoundException notFound(Long positionId) {
        return new NotFoundException("직위를 찾을 수 없습니다. id=" + positionId);
    }

    private static BusinessException duplicatedCode(String code) {
        return new BusinessException("이미 사용 중인 직위코드입니다 (미사용 직위 포함): " + code);
    }
}
