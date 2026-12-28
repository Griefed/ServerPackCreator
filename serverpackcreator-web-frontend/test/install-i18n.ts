import { config } from '@vue/test-utils'
import { createI18n } from 'vue-i18n'
import messages from '@/i18n'

// Component tests see the app's own messages, installed the way src/boot/i18n.ts installs them, so a component
// using `$t` mounts as it does in the app. Loaded via vitest.config.js `setupFiles`.
config.global.plugins = [
  ...(config.global.plugins ?? []),
  createI18n({ locale: 'en-US', globalInjection: true, messages })
]
