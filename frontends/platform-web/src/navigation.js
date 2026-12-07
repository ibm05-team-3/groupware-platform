/**
 * @author 조휘재
 * 작성일: 2026-12-07
 */

import ScreenPage from './pages/ScreenPage'
import MonitoringPage from './features/dashboard/pages/MonitoringPage'
import MembersPage from './pages/MembersPage'

/** 관리자 사이드 메뉴와 그 메뉴가 여는 화면. */
export const navigation = [
  {
    label: '대시보드',
    items: [
      {
        label: '시스템 모니터링',
        to: '/monitoring',
        page: MonitoringPage,
      },
    ],
  },
  {
    label: '운영',
    items: [
      {
        label: '회원 관리',
        to: '/operations/members',
        page: MembersPage,
      },
    ],
  },
]

/** 메뉴 항목만 모아 라우트에 넘긴다. */
export const screens = navigation.flatMap(
    (section) => section.items
)

/** 없는 주소에 쓰는 화면. */
export const notFoundScreen = {
  label: '페이지를 찾을 수 없습니다',
  to: '*',
  page: ScreenPage,
}
