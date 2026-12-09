/** 오늘 날짜 YYYY-MM-DD (내 PC 기준. toISOString 은 UTC 라 오전 9시 전엔 어제가 된다) */
export const todayText = () => {
  const d = new Date()
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}
