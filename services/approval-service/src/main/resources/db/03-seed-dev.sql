/*
 * 날짜: 2026-12-02
 * 버전: 2.0.0
 * 작성자: 문경완
 * 설명: 로컬 개발용 기본 결재 양식 5종 초기 데이터 (fields_json 통합 스키마)
 */

INSERT INTO approval_forms (tenant_id, code, name, default_line_id, fields_json, use_yn, created_by)
VALUES
    (
        '00000000-0000-0000-0000-000000000001', 'VAC', '휴가 신청서', NULL,
        '[
          {"fieldKey":"leave_type","fieldName":"휴가 유형","fieldType":"SELECT","optionsJson":["연차","오전 반차","오후 반차","병가","경조사"],"required":true,"sortOrder":1},
          {"fieldKey":"start_date","fieldName":"시작일","fieldType":"DATE","optionsJson":null,"required":true,"sortOrder":2},
          {"fieldKey":"end_date","fieldName":"종료일","fieldType":"DATE","optionsJson":null,"required":true,"sortOrder":3},
          {"fieldKey":"days","fieldName":"일수","fieldType":"NUMBER","optionsJson":null,"required":true,"sortOrder":4},
          {"fieldKey":"reason","fieldName":"사유","fieldType":"TEXTAREA","optionsJson":null,"required":false,"sortOrder":5}
        ]'::jsonb,
        'Y', '00000000-0000-0000-0000-000000000001'
    ),
    (
        '00000000-0000-0000-0000-000000000001', 'EXP', '지출 결의서', NULL,
        '[
          {"fieldKey":"expense_category","fieldName":"지출 구분","fieldType":"SELECT","optionsJson":["복리후생","교통비","식비","소모품비","접대비","기타"],"required":true,"sortOrder":1},
          {"fieldKey":"payment_method","fieldName":"결제 수단","fieldType":"SELECT","optionsJson":["법인카드","개인카드","계좌이체","현금"],"required":true,"sortOrder":2},
          {"fieldKey":"expense_date","fieldName":"지출일","fieldType":"DATE","optionsJson":null,"required":true,"sortOrder":3},
          {"fieldKey":"items","fieldName":"지출 내역","fieldType":"ITEM_LIST","optionsJson":{"columns":[{"key":"item_name","label":"지출 항목","type":"TEXT"},{"key":"amount","label":"금액(원)","type":"NUMBER"}],"sum_key":"amount"},"required":true,"sortOrder":4},
          {"fieldKey":"total_amount","fieldName":"합계 금액","fieldType":"NUMBER","optionsJson":null,"required":true,"sortOrder":5},
          {"fieldKey":"reason","fieldName":"지출 사유","fieldType":"TEXTAREA","optionsJson":null,"required":true,"sortOrder":6}
        ]'::jsonb,
        'Y', '00000000-0000-0000-0000-000000000001'
    ),
    (
        '00000000-0000-0000-0000-000000000001', 'TRP', '출장 신청서', NULL,
        '[
          {"fieldKey":"destination","fieldName":"출장지","fieldType":"TEXT","optionsJson":null,"required":true,"sortOrder":1},
          {"fieldKey":"departure_date","fieldName":"출발일","fieldType":"DATE","optionsJson":null,"required":true,"sortOrder":2},
          {"fieldKey":"return_date","fieldName":"복귀일","fieldType":"DATE","optionsJson":null,"required":true,"sortOrder":3},
          {"fieldKey":"transport","fieldName":"교통수단","fieldType":"SELECT","optionsJson":["KTX","항공","자차","법인차량","시외버스","기타"],"required":true,"sortOrder":4},
          {"fieldKey":"estimated_cost","fieldName":"예상 경비","fieldType":"NUMBER","optionsJson":null,"required":true,"sortOrder":5},
          {"fieldKey":"companions","fieldName":"동행자","fieldType":"TEXT","optionsJson":null,"required":false,"sortOrder":6},
          {"fieldKey":"purpose","fieldName":"출장 목적","fieldType":"TEXTAREA","optionsJson":null,"required":true,"sortOrder":7}
        ]'::jsonb,
        'Y', '00000000-0000-0000-0000-000000000001'
    ),
    (
        '00000000-0000-0000-0000-000000000001', 'DRF', '업무 기안서', NULL,
        '[
          {"fieldKey":"draft_type","fieldName":"기안 구분","fieldType":"SELECT","optionsJson":["품의","보고","업무 협조"],"required":true,"sortOrder":1},
          {"fieldKey":"desired_date","fieldName":"시행 희망일","fieldType":"DATE","optionsJson":null,"required":true,"sortOrder":2},
          {"fieldKey":"content","fieldName":"본문","fieldType":"TEXTAREA","optionsJson":null,"required":true,"sortOrder":3}
        ]'::jsonb,
        'Y', '00000000-0000-0000-0000-000000000001'
    ),
    (
        '00000000-0000-0000-0000-000000000001', 'PUR', '구매 요청서', NULL,
        '[
          {"fieldKey":"item_name","fieldName":"품목명","fieldType":"TEXT","optionsJson":null,"required":true,"sortOrder":1},
          {"fieldKey":"quantity","fieldName":"수량","fieldType":"NUMBER","optionsJson":null,"required":true,"sortOrder":2},
          {"fieldKey":"estimated_cost","fieldName":"예상 금액","fieldType":"NUMBER","optionsJson":null,"required":true,"sortOrder":3},
          {"fieldKey":"reason","fieldName":"요청 사유","fieldType":"TEXTAREA","optionsJson":null,"required":true,"sortOrder":4}
        ]'::jsonb,
        'N', '00000000-0000-0000-0000-000000000001'
    )
    ON CONFLICT (tenant_id, code) DO NOTHING;