/**
 * 메신저 아이콘·팝업의 위치 계산. DOM 을 읽지 않는 순수 함수다.
 * 링키 아이콘(오른쪽 아래, 56px) 바로 위에 메신저 아이콘(48px)을 쌓고, 팝업은 그 아이콘 위에서 열린다.
 * 링키 패널이 열려 아이콘이 사라지면 메신저 아이콘이 그 자리로 내려오고, 패널 너비만큼 왼쪽으로 비킨다.
 */
export const EDGE = 24 // 화면 가장자리와 아이콘 사이
export const LINKY_SIZE = 56
export const FAB_SIZE = 48
export const GAP = 12 // 아이콘 사이, 아이콘과 팝업 사이

/** 링키 아이콘(56px)과 가운데 줄이 맞도록 메신저 아이콘(48px)을 안쪽으로 들인다. */
const CENTER_INSET = (LINKY_SIZE - FAB_SIZE) / 2

/**
 * @param {{ linkyOpen: boolean, shift?: number }} options
 *   linkyOpen: 링키 패널이 열려 있는가. shift: 열려 있을 때 패널이 차지하는 너비(px).
 */
export function launcherPosition({ linkyOpen, shift = 0 }) {
  const fabBottom = linkyOpen ? EDGE : EDGE + LINKY_SIZE + GAP
  const right = EDGE + CENTER_INSET + Math.max(0, linkyOpen ? shift : 0)
  return {
    fabBottom,
    fabRight: right,
    popupBottom: fabBottom + FAB_SIZE + GAP,
    popupRight: right - CENTER_INSET,
  }
}

/** 이 주소에서는 메신저 화면 자체가 열려 있으므로 아이콘·팝업을 두지 않는다. */
export function onMessengerPage(pathname) {
  return pathname === '/messenger' || pathname.startsWith('/messenger/')
}
