package com.goodlifecoder.groupware.hr.commoncode.dto;

import com.goodlifecoder.groupware.hr.commoncode.CommonCode;

public record CommonCodeResponse(
        Long id,
        String groupCode,
        String code,
        String name,
        String nameEn,
        String abbrName,
        String abbrNameEn,
        int sortOrder,
        String ref1,
        String ref2,
        String remark,
        boolean useYn
) {
    public static CommonCodeResponse from(CommonCode code) {
        return new CommonCodeResponse(code.getId(), code.getGroupCode(), code.getCode(), code.getName(),
                code.getNameEn(), code.getAbbrName(), code.getAbbrNameEn(), code.getSortOrder(),
                code.getRef1(), code.getRef2(), code.getRemark(), code.isUseYn());
    }
}
