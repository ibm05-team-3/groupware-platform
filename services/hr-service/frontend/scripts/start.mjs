// 프론트(Vite 5173) 실행 스크립트. 추가 라이브러리 없이 Node 기본 모듈만 쓴다.
// - npm start (--web-only): 백엔드는 VS Code F5(디버그 콘솔)로만 띄우므로 여기서는 띄우지 않고,
//   8083 이 열릴 때까지 기다렸다가 프론트만 띄운다. (먼저 띄우면 첫 화면 조회가 프록시 오류로 실패)
// - npm run start:all: 디버거 없이 터미널에서 백엔드(bootRun, local 프로필 8083)와 프론트를 한 번에 띄운다.
//   8083 이 이미 열려 있으면 백엔드는 다시 띄우지 않는다. Ctrl+C 한 번에 둘 다 종료.
import { spawn, spawnSync } from 'node:child_process'
import { existsSync } from 'node:fs'
import net from 'node:net'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const frontendDir = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const serviceDir = path.resolve(frontendDir, '..')
const isWindows = process.platform === 'win32'
const BACKEND_PORT = 8083
const BACKEND_WAIT_SECONDS = 180
const webOnly = process.argv.includes('--web-only')

const children = []

// 명령은 문자열 하나로 넘긴다 (Windows 의 .bat/.cmd 는 shell 로만 실행되고, 인자 배열 + shell 조합은 Node 가 경고함)
function run(name, commandLine, cwd) {
  const child = spawn(commandLine, { cwd, shell: true, stdio: ['ignore', 'pipe', 'pipe'] })
  const prefix = (chunk) =>
    chunk
      .toString()
      .split(/\r?\n/)
      .filter((line) => line.length > 0)
      .map((line) => `[${name}] ${line}`)
      .join('\n') + '\n'
  child.stdout.on('data', (c) => process.stdout.write(prefix(c)))
  child.stderr.on('data', (c) => process.stderr.write(prefix(c)))
  child.on('exit', (code) => {
    console.log(`[${name}] 종료 (code ${code})`)
    shutdown(code ?? 0)
  })
  children.push(child)
  return child
}

function isPortOpen(port) {
  return new Promise((resolve) => {
    const socket = net.connect({ port, host: '127.0.0.1' })
    socket.once('connect', () => {
      socket.destroy()
      resolve(true)
    })
    socket.once('error', () => resolve(false))
  })
}

async function waitForPort(port, seconds) {
  for (let i = 0; i < seconds; i++) {
    if (await isPortOpen(port)) return true
    await new Promise((r) => setTimeout(r, 1000))
  }
  return false
}

async function waitForSampleData(seconds) {
  for (let i = 0; i < seconds; i++) {
    try {
      const res = await fetch(`http://127.0.0.1:${BACKEND_PORT}/hr/departments`) // 백엔드에 직접 (게이트웨이·Vite 를 거치지 않으므로 /hr-service 없이)
      if (res.ok && (await res.json()).length > 0) return true
    } catch {
      // 아직 준비 중
    }
    await new Promise((r) => setTimeout(r, 1000))
  }
  return false
}

let stopping = false
function shutdown(code = 0) {
  if (stopping) return
  stopping = true
  for (const child of children) {
    if (child.exitCode !== null) continue
    // Windows 에서는 shell(cmd) → gradlew → java 로 이어지므로 프로세스 트리째 끝내야 java 가 남지 않는다
    if (isWindows) spawnSync('taskkill', ['/pid', String(child.pid), '/T', '/F'], { stdio: 'ignore' })
    else child.kill('SIGTERM')
  }
  process.exit(code)
}
process.on('SIGINT', () => shutdown(0))
process.on('SIGTERM', () => shutdown(0))

if (!existsSync(path.join(frontendDir, 'node_modules'))) {
  console.log('[web] node_modules 가 없어 npm install 을 먼저 실행합니다.')
  const install = spawnSync('npm install', { cwd: frontendDir, shell: true, stdio: 'inherit' })
  if (install.status !== 0) process.exit(install.status ?? 1)
}

if (webOnly) {
  console.log(`[api] 백엔드는 VS Code F5(디버그 콘솔)로 실행 → ${BACKEND_PORT} 포트가 열릴 때까지 기다립니다.`)
  if (!(await waitForPort(BACKEND_PORT, BACKEND_WAIT_SECONDS))) {
    console.error(`[api] ${BACKEND_WAIT_SECONDS}초 안에 ${BACKEND_PORT} 포트가 열리지 않았습니다. 디버그 콘솔의 백엔드 로그를 확인하세요.`)
    process.exit(1)
  }
  const seeded = await waitForSampleData(30)
  console.log(seeded ? '[api] 백엔드 준비 완료 (샘플 데이터 적재됨)' : '[api] 백엔드 준비 완료 (샘플 데이터 확인 안 됨)')
} else if (await isPortOpen(BACKEND_PORT)) {
  console.log(`[api] ${BACKEND_PORT} 포트가 이미 사용 중 → 실행 중인 백엔드를 그대로 씁니다.`)
} else {
  console.log('[api] 백엔드 시작 (gradlew bootRun, local 프로필)')
  // 절대 경로로 실행: cmd 가 현재 폴더의 실행 파일을 찾지 않도록 설정된 환경(NoDefaultCurrentDirectoryInExePath)도 있다
  const gradlew = path.join(serviceDir, isWindows ? 'gradlew.bat' : 'gradlew')
  run('api', `"${gradlew}" bootRun --console=plain`, serviceDir)
  if (!(await waitForPort(BACKEND_PORT, BACKEND_WAIT_SECONDS))) {
    console.error(`[api] ${BACKEND_WAIT_SECONDS}초 안에 ${BACKEND_PORT} 포트가 열리지 않았습니다.`)
    shutdown(1)
  }
  // 포트는 샘플 데이터 적재(LocalSampleData)보다 먼저 열리므로, 부서가 조회될 때까지 조금 더 기다린다
  const seeded = await waitForSampleData(30)
  console.log(seeded ? '[api] 백엔드 준비 완료 (샘플 데이터 적재됨)' : '[api] 백엔드 준비 완료 (샘플 데이터 확인 안 됨)')
}

console.log('[web] 프론트 시작 → http://localhost:5173')
run('web', 'npx vite', frontendDir)
