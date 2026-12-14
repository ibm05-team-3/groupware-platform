package com.goodlifecoder.groupware.hr.commoncode.dto;

import com.goodlifecoder.groupware.hr.commoncode.CommonCodeGroup;

public record CommonCodeGroupResponse(
        Long id,
        String groupCode,
        String name,
        int sortOrder,
        String remark,
        boolean useYn
) {
    public static CommonCodeGroupResponse from(CommonCodeGroup group) {
        return new CommonCodeGroupResponse(group.getId(), group.getGroupCode(), group.getName(),
                group.getSortOrder(), group.getRemark(), group.isUseYn());
    }
}
