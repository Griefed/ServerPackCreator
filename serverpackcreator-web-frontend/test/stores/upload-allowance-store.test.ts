import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { uploadAllowanceStore } from '@/stores/upload-allowance-store'
import { modpacks } from '@/boot/axios'

// Mocking the boot module keeps the network and the Quasar-only boot wrappers out, as setting-store.test.js does.
vi.mock('@/boot/axios', () => ({
  modpacks: { get: vi.fn() }
}))

/** The browser's clock in every test. */
const NOW = new Date('2027-03-27T12:00:00Z')

/** An allowance as the server reports it, limited to five an hour unless a test says otherwise. */
function allowance(fields: {
  enabled?: boolean, remaining?: number | null, retryAfterSeconds?: number | null, bannedUntil?: string,
  blacklisted?: boolean
} = {}) {
  const enabled = fields.enabled ?? true
  return {
    data: {
      enabled,
      limit: enabled ? 5 : null,
      remaining: fields.remaining ?? (enabled ? 5 : null),
      resetsAt: enabled ? '2027-03-27T12:30:00Z' : null,
      retryAfterSeconds: fields.retryAfterSeconds ?? null,
      banned: fields.bannedUntil !== undefined,
      bannedUntil: fields.bannedUntil ?? null,
      blacklisted: fields.blacklisted ?? false
    }
  }
}

/**
 * The upload allowance the upload page offers uploads by: what the allowance route reports, what a refusal for the
 * limit says, and that a failure to ask never locks anybody out, since the server enforces the limit anyway.
 */
describe('uploadAllowanceStore', () => {
  beforeEach(() => {
    vi.useFakeTimers()
    vi.setSystemTime(NOW)
    setActivePinia(createPinia())
    vi.mocked(modpacks.get).mockReset()
  })

  afterEach(() => {
    vi.useRealTimers()
  })

  it('asks the allowance route and takes in what it reports', async () => {
    vi.mocked(modpacks.get).mockResolvedValueOnce(allowance({ remaining: 3 }))
    const store = uploadAllowanceStore()

    await store.refresh()

    expect(modpacks.get).toHaveBeenCalledWith('upload/allowance')
    expect(store.enabled).toBe(true)
    expect(store.limit).toBe(5)
    expect(store.remaining).toBe(3)
    expect(store.exhausted).toBe(false)
  })

  it('a used-up allowance is available again after the seconds the server names, by this browser\'s clock', async () => {
    vi.mocked(modpacks.get).mockResolvedValueOnce(allowance({ remaining: 0, retryAfterSeconds: 720 }))
    const store = uploadAllowanceStore()

    await store.refresh()

    expect(store.exhausted).toBe(true)
    expect(store.availableAt).toBe(NOW.getTime() + 720_000)
  })

  it('a refusal for the limit uses up the allowance for the seconds it names', () => {
    const store = uploadAllowanceStore()

    store.refusedFor(90)

    expect(store.enabled).toBe(true)
    expect(store.remaining).toBe(0)
    expect(store.exhausted).toBe(true)
    expect(store.availableAt).toBe(NOW.getTime() + 90_000)
  })

  it('a failed request offers uploads again rather than locking anybody out', async () => {
    const store = uploadAllowanceStore()
    store.refusedFor(90)
    expect(store.exhausted, 'precondition: the refusal used up the allowance').toBe(true)
    vi.mocked(modpacks.get).mockRejectedValueOnce(new Error('Network Error'))

    await expect(store.refresh()).resolves.toBeUndefined()

    expect(store.exhausted).toBe(false)
  })

  // Vacuous against a store that ignores every answer; it pins that a disabled limit offers uploads.
  it('a disabled limit offers uploads', async () => {
    vi.mocked(modpacks.get).mockResolvedValueOnce(allowance({ enabled: false }))
    const store = uploadAllowanceStore()

    await store.refresh()

    expect(store.enabled).toBe(false)
    expect(store.exhausted).toBe(false)
  })

  it('a banned address may upload again only once its ban ends', async () => {
    vi.mocked(modpacks.get).mockResolvedValueOnce(allowance({ bannedUntil: '2027-03-28T12:00:00Z' }))
    const store = uploadAllowanceStore()

    await store.refresh()

    expect(store.banned).toBe(true)
    expect(store.exhausted).toBe(true)
    expect(store.availableAt).toBe(Date.parse('2027-03-28T12:00:00Z'))
  })

  it('a ban whose end is malformed is asked about again after a minute, not never', async () => {
    vi.mocked(modpacks.get).mockResolvedValueOnce(allowance({ bannedUntil: 'until further notice' }))
    const store = uploadAllowanceStore()

    await store.refresh()

    expect(store.banned).toBe(true)
    expect(store.availableAt, 'a malformed instant left no time at which to ask again').not.toBeNaN()
    expect(store.availableAt).toBe(NOW.getTime() + 60_000)
  })

  it('a ban the server no longer reports is lifted', async () => {
    const store = uploadAllowanceStore()
    store.bannedUntilAt('2027-03-28T12:00:00Z')
    expect(store.banned, 'precondition: the ban was recorded').toBe(true)
    vi.mocked(modpacks.get).mockResolvedValueOnce(allowance({ remaining: 3 }))

    await store.refresh()

    expect(store.banned).toBe(false)
    expect(store.exhausted).toBe(false)
  })

  it('a blacklisted address is offered no upload, and no time at which one would be', async () => {
    vi.mocked(modpacks.get).mockResolvedValueOnce(allowance({ blacklisted: true }))
    const store = uploadAllowanceStore()

    await store.refresh()

    expect(store.blacklisted).toBe(true)
    expect(store.exhausted).toBe(true)
    expect(store.availableAt).toBeNull()
  })

  it('an upload refused for the blacklist takes uploads off offer for good', () => {
    const store = uploadAllowanceStore()

    store.refusedByBlacklist()

    expect(store.blacklisted).toBe(true)
    expect(store.exhausted).toBe(true)
  })

  it('an address the server no longer reports as blacklisted is offered uploads again', async () => {
    const store = uploadAllowanceStore()
    store.refusedByBlacklist()
    expect(store.blacklisted, 'precondition: the refusal was recorded').toBe(true)
    vi.mocked(modpacks.get).mockResolvedValueOnce(allowance({ remaining: 3 }))

    await store.refresh()

    expect(store.blacklisted).toBe(false)
    expect(store.exhausted).toBe(false)
  })

  it('a failed request offers uploads even to an address the blacklist named, since the server decides', async () => {
    const store = uploadAllowanceStore()
    store.refusedByBlacklist()
    expect(store.blacklisted, 'precondition: the refusal was recorded').toBe(true)
    vi.mocked(modpacks.get).mockRejectedValueOnce(new Error('Network Error'))

    await store.refresh()

    expect(store.blacklisted).toBe(false)
    expect(store.exhausted).toBe(false)
  })
})
