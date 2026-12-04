/** 검증 전용 Vite 설정: 기존 플러그인은 재사용하고 개인 .env 로딩만 끈다. */
import { mergeConfig } from 'vite'
import config from '../../vite.config.js'
export default mergeConfig(config, { envDir: false })
