/** 로컬 개발에서 화면이 공유하는 등록 도메인. */
const DEV_DOMAIN = 'lvh.me'

/** 운영 회원 화면 호스트. 테넌트 화면은 그 앞에 슬러그를 붙인다. */
const PROD_APEX = 'user.darkhanmarie.site'

const SLUG = /^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$/

function normalize(hostname) {
  return String(hostname ?? '').trim().toLowerCase().replace(/\.$/, '')
}

/** 로컬 개발 호스트. 루프백 이름으로 열어도 링크는 로컬 등록 도메인으로 보낸다. */
function devHost(hostname) {
  const host = normalize(hostname)
  return host === 'localhost' || host.endsWith('.localhost') || host === DEV_DOMAIN || host.endsWith(`.${DEV_DOMAIN}`)
}

/** 운영 회원 화면과 그 테넌트 서브도메인. */
function prodTenantHost(hostname) {
  const host = normalize(hostname)
  return host === PROD_APEX || host.endsWith(`.${PROD_APEX}`)
}

function slugLabel(host, apex) {
  const suffix = `.${apex}`
  if (!host.endsWith(suffix)) return ''
  const label = host.slice(0, -suffix.length)
  if (!SLUG.test(label)) return ''
  return label
}

/** 테넌트 서브도메인을 뺀 앱 주소. */
export function appUrl(path, page) {
  const protocol = page.protocol || 'http:'
  const hostname = normalize(page.hostname)
  const port = page.port ? `:${page.port}` : ''
  let host = hostname
  if (devHost(hostname)) host = DEV_DOMAIN
  else if (prodTenantHost(hostname)) host = PROD_APEX
  const suffix = path.startsWith('/') ? path : `/${path}`
  return `${protocol}//${host}${port}${suffix}`
}

/** 고른 테넌트의 조직원 화면. */
export function tenantHomeUrl(slug, page) {
  const protocol = page.protocol || 'http:'
  const hostname = normalize(page.hostname)
  const port = page.port ? `:${page.port}` : ''
  if (devHost(hostname)) {
    return `${protocol}//${slug}.${DEV_DOMAIN}${port}/members`
  }
  if (prodTenantHost(hostname)) {
    return `${protocol}//${slug}.${PROD_APEX}/members`
  }
  return '/members'
}

/** 테넌트 주소의 slug. 회원 화면 자체는 빈 문자열이다. */
export function tenantSlug(hostname) {
  const host = normalize(hostname)
  return slugLabel(host, DEV_DOMAIN) || slugLabel(host, PROD_APEX)
}
