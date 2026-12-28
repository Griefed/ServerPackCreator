import { defineStore } from 'pinia'
import { modpacks } from '@/boot/axios'
import type { UploadAllowance } from '@/types/api'

interface UploadAllowanceState {
  enabled: boolean
  limit: number | null
  remaining: number | null
  /** When, by this browser's clock, an upload would be admitted again; `null` while one would be now. */
  availableAt: number | null
  /** When the address's ban ends, as the server wrote it; `null` while it is not banned. */
  bannedUntil: string | null
  /** Whether the server's blacklist names this address, which then may never upload. */
  blacklisted: boolean
}

/** How long a ban whose end cannot be read is believed before the server is asked again. */
const UNREADABLE_BAN_RETRY_MS = 60_000

/**
 * This address's upload allowance: what the server reports, and what a refused upload says. The server enforces the
 * limit; this only keeps the upload page from offering an upload it would refuse.
 */
export const uploadAllowanceStore = defineStore('uploadAllowance', {
  state: (): UploadAllowanceState => ({
    enabled: false,
    limit: null,
    remaining: null,
    availableAt: null,
    bannedUntil: null,
    blacklisted: false
  }),

  getters: {
    exhausted: (state): boolean => state.blacklisted || state.availableAt !== null,
    banned: (state): boolean => state.bannedUntil !== null
  },

  actions: {
    /**
     * Asks the server for the allowance. Never rejects: a failure offers uploads again, because the server enforces
     * the limit whatever this says and must not be second-guessed into locking anybody out.
     */
    async refresh(): Promise<void> {
      try {
        const response = await modpacks.get('upload/allowance')
        this.apply(response.data)
      } catch {
        this.availableAt = null
        this.bannedUntil = null
        this.blacklisted = false
      }
    },

    /**
     * Takes in an allowance the server reported. The blacklist outlasts any ban and a ban the hour's limit, so the
     * longest that applies decides.
     */
    apply(allowance: UploadAllowance) {
      this.enabled = allowance.enabled
      this.limit = allowance.limit
      this.remaining = allowance.remaining
      this.blacklisted = allowance.blacklisted === true
      if (this.blacklisted) {
        this.bannedUntil = null
        this.availableAt = null
        return
      }
      if (allowance.banned && allowance.bannedUntil) {
        this.bannedUntilAt(allowance.bannedUntil)
        return
      }
      this.bannedUntil = null
      this.availableAt = allowance.enabled && allowance.remaining === 0 && allowance.retryAfterSeconds !== null
        ? Date.now() + allowance.retryAfterSeconds * 1000
        : null
    },

    /**
     * Records that the address is banned until [until], an instant the server wrote. An instant that cannot be read
     * is asked about again after a pause, since no time that never comes would ever refresh the ban.
     */
    bannedUntilAt(until: string) {
      this.bannedUntil = until
      const end = Date.parse(until)
      this.availableAt = Number.isNaN(end) ? Date.now() + UNREADABLE_BAN_RETRY_MS : end
    },

    /** Records an upload refused for the limit, which may be retried after [retryAfterSeconds]. */
    refusedFor(retryAfterSeconds: number) {
      this.enabled = true
      this.remaining = 0
      this.availableAt = Date.now() + retryAfterSeconds * 1000
    },
    /** Records an upload refused because the blacklist names this address: no wait ends that. */
    refusedByBlacklist() {
      this.blacklisted = true
      this.availableAt = null
    }
  }
})
