<template>
  <div v-if="store.enabled || store.banned || store.blacklisted" data-test="upload-allowance">
    <q-banner v-if="store.blacklisted" dense rounded class="bg-negative text-white">
      <template #avatar>
        <q-icon name="block"/>
      </template>
      {{ $t('upload.blacklisted') }}
    </q-banner>
    <q-banner v-else-if="store.banned" dense rounded class="bg-negative text-white">
      <template #avatar>
        <q-icon name="block"/>
      </template>
      {{ $t('upload.banned', { time: formatInstant(store.bannedUntil ?? '') }) }}
    </q-banner>
    <q-banner v-else-if="store.exhausted" dense rounded class="bg-warning text-black">
      <template #avatar>
        <q-icon name="hourglass_top"/>
      </template>
      {{ $t('upload.exhausted', { time: $t(waitUnit, waitCount) }) }}
    </q-banner>
    <div v-else-if="store.remaining !== null && store.limit !== null" class="text-caption">
      {{ $t('upload.remaining', { remaining: store.remaining, limit: store.limit }) }}
    </div>
  </div>
</template>

<script setup lang="ts">
// Says how many uploads this address has left this hour and, once none are or the address is paused after a threat,
// when the next one is possible, by this browser's clock; or that the server's blacklist refuses it for good. It asks
// the server again only once that time has come, never on a timer before it.
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { uploadAllowanceStore } from '@/stores/upload-allowance-store'
import { formatInstant } from '@/utils/format'

const MINUTE_MS = 60_000

const store = uploadAllowanceStore()
const now = ref(Date.now())
let ticker: ReturnType<typeof setInterval> | undefined
let asking = false

const waitMs = computed(() => Math.max(0, (store.availableAt ?? now.value) - now.value))
/** Minutes, rounded up, from a minute on; seconds below it. */
const waitUnit = computed(() => (waitMs.value >= MINUTE_MS ? 'upload.minutes' : 'upload.seconds'))
const waitCount = computed(() =>
  waitMs.value >= MINUTE_MS ? Math.ceil(waitMs.value / MINUTE_MS) : Math.max(1, Math.ceil(waitMs.value / 1000))
)

function tick() {
  now.value = Date.now()
  if (store.availableAt !== null && now.value >= store.availableAt && !asking) {
    asking = true
    store.refresh().finally(() => {
      asking = false
    })
  }
}

onMounted(() => {
  ticker = setInterval(tick, 1000)
})

onBeforeUnmount(() => {
  clearInterval(ticker)
})
</script>
