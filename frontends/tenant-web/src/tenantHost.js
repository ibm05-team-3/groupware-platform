/** 로컬 개발에서 화면이 공유하는 등록 도메인. */
const DEV_DOMAIN = 'lvh.me'

/** 로컬 개발 호스트. `localhost` 로 열어도 링크는 `lvh.me` 로 보낸다. */
function devHost(hostname) {
  const host = String(hostname ?? '').trim().toLowerCase().replace(/\.$/, '')
  return host === 'localhost' || host.endsWith('.localhost') || host === DEV_DOMAIN || host.endsWith(`.${DEV_DOMAIN}`)
}

/** 테넌트 서브도메인을 뺀 앱 주소. 로컬은 `lvh.me` 다. */
export function appUrl(path, page) {
  const protocol = page.protocol || 'http:'
  const hostname = String(page.hostname ?? '')
  const port = page.port ? `:${page.port}` : ''
  const host = devHost(hostname) ? DEV_DOMAIN : hostname
  const suffix = path.startsWith('/') ? path : `/${path}`
  return `${protocol}//${host}${port}${suffix}`
}

/** 로컬에서 고른 테넌트의 조직원 화면. 그 밖에서는 `/members` 다. */
export function tenantHomeUrl(slug, page) {
  const protocol = page.protocol || 'http:'
  const hostname = String(page.hostname ?? '')
  const port = page.port ? `:${page.port}` : ''
  if (devHost(hostname)) {
    return `${protocol}//${slug}.${DEV_DOMAIN}${port}/members`
  }
  return '/members'
}

/** 로컬 테넌트 주소의 slug. `lvh.me` 자체는 빈 문자열이다. */
export function tenantSlug(hostname) {
  const host = String(hostname ?? '').trim().toLowerCase().replace(/\.$/, '')
  const suffix = `.${DEV_DOMAIN}`
  if (!host.endsWith(suffix)) return ''
  const label = host.slice(0, -suffix.length)
  if (!/^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$/.test(label)) return ''
  return label
}
