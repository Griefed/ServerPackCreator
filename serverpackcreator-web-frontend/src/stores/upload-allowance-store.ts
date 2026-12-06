import { defineStore } from 'pinia'
import type { UploadAllowance } from '@/types/api'

interface UploadAllowanceState {
  enabled: boolean
  limit: number | null
  remaining: number | null
  /** When, by this browser's clock, an upload would be admitted again; `null` while one would be now. */
  availableAt: number | null
}

/**
 * This address's upload allowance: what the server reports, and what a refused upload says. The server enforces the
 * limit; this only keeps the upload page from offering an upload it would refuse.
 */
export const uploadAllowanceStore = defineStore('uploadAllowance', {
  state: (): UploadAllowanceState => ({
    enabled: false,
    limit: null,
    remaining: null,
    availableAt: null
  }),

  getters: {
    exhausted: (state): boolean => state.availableAt !== null
  },

  actions: {
    /** Asks the server for the allowance. */
    async refresh(): Promise<void> {
      return Promise.resolve()
    },

    /** Takes in an allowance the server reported. */
    apply(allowance: UploadAllowance) {
      void allowance
    },

    /** Records an upload refused for the limit, which may be retried after [retryAfterSeconds]. */
    refusedFor(retryAfterSeconds: number) {
      void retryAfterSeconds
    }
  }
})
