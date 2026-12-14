package com.goodlifecoder.groupware.hr.orgchart.dto;

import com.goodlifecoder.groupware.hr.orgchart.OrgChart;

import java.time.LocalDate;
import java.time.OffsetDateTime;

public record OrgChartResponse(
        Long id,
        LocalDate revisionDate,
        String name,
        boolean confirmedYn,
        OffsetDateTime confirmedAt
) {
    public static OrgChartResponse from(OrgChart chart) {
        return new OrgChartResponse(chart.getId(), chart.getRevisionDate(), chart.getName(),
                chart.isConfirmedYn(), chart.getConfirmedAt());
    }
}
