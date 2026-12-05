<template>
  <q-chip
    v-if="visible"
    data-test="reset-countdown"
    square
    :icon="resetting ? 'hourglass_top' : 'restart_alt'"
    :color="warning || resetting ? 'warning' : undefined"
    :text-color="warning || resetting ? 'black' : undefined"
  >
    <span v-if="resetting">{{ $t('reset.resetting') }}</span>
    <span v-else-if="warning">{{ $t('reset.warning', { time: formatted }) }}</span>
    <span v-else>{{ $t('reset.countdown', { time: formatted }) }}</span>
  </q-chip>
</template>

<script setup lang="ts">
// Counts down to the webservice's next reset, against the server's clock rather than the browser's, and fetches the
// settings again only once it reaches zero: after a short delay, backing off for as long as the server answers 503.
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { settingsStore } from '@/stores/setting-store'

const WARNING_MS = 10 * 60 * 1000
const FIRST_RETRY_MS = 5000
const MAX_RETRY_MS = 60 * 1000

const store = settingsStore()
const now = ref(Date.now())
const resetting = ref(false)
let ticker: ReturnType<typeof setInterval> | undefined
let retry: ReturnType<typeof setTimeout> | undefined

/** Time left until the next reset, by the server's clock; `null` when there is no next reset. */
const remainingMs = computed(() => {
  if (store.nextReset === null) {
    return null
  }
  return Date.parse(store.nextReset) - (now.value + store.clockOffsetMs)
})

const visible = computed(() => store.resetEnabled && remainingMs.value !== null)
const warning = computed(() => remainingMs.value !== null && remainingMs.value <= WARNING_MS)
const formatted = computed(() => formatDuration(Math.max(0, remainingMs.value ?? 0)))

/** `1:02:03` from an hour on, `02:03` below it. */
function formatDuration(ms: number): string {
  const seconds = Math.ceil(ms / 1000)
  const hours = Math.floor(seconds / 3600)
  const minutes = Math.floor((seconds % 3600) / 60)
  const pad = (value: number) => String(value).padStart(2, '0')
  const rest = `${pad(minutes)}:${pad(seconds % 60)}`
  return hours > 0 ? `${hours}:${rest}` : rest
}

function tick() {
  now.value = Date.now()
  if (visible.value && !resetting.value && remainingMs.value !== null && remainingMs.value <= 0) {
    resetting.value = true
    refetchAfter(FIRST_RETRY_MS)
  }
}

function refetchAfter(delayMs: number) {
  retry = setTimeout(() => {
    store.refresh()
      .then(() => {
        now.value = Date.now()
        resetting.value = false
      })
      .catch((error: { response?: { status?: number } }) => {
        if (error.response?.status === 503) {
          refetchAfter(Math.min(delayMs * 2, MAX_RETRY_MS))
        }
      })
  }, delayMs)
}

onMounted(() => {
  // A failure leaves the countdown hidden; the pages that need the settings report it themselves.
  store.refresh().catch(() => undefined)
  ticker = setInterval(tick, 1000)
})

onBeforeUnmount(() => {
  clearInterval(ticker)
  clearTimeout(retry)
})
</script>
