import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import UploadAllowanceNotice from '@/components/UploadAllowanceNotice.vue'
import { uploadAllowanceStore } from '@/stores/upload-allowance-store'
import { modpacks } from '@/boot/axios'
import { formatInstant } from '@/utils/format'

vi.mock('@/boot/axios', () => ({
  modpacks: { get: vi.fn() }
}))

/** The browser's clock in every test, unless a test moves it. */
const NOW = new Date('2027-03-27T12:00:00Z')

/**
 * The notice beside the upload control: how many uploads are left this hour and, once none are, when the next one is
 * possible, counted down, with the allowance asked for again only once that time has come.
 */
describe('UploadAllowanceNotice', () => {
  beforeEach(() => {
    vi.useFakeTimers()
    vi.setSystemTime(NOW)
    setActivePinia(createPinia())
    vi.mocked(modpacks.get).mockReset()
  })

  afterEach(() => {
    vi.useRealTimers()
  })

  async function mountWith(state: {
    enabled: boolean, limit: number | null, remaining: number | null, availableAt: number | null, bannedUntil?: string | null,
    blacklisted?: boolean
  }) {
    uploadAllowanceStore().$patch(state)
    const wrapper = mount(UploadAllowanceNotice)
    await flushPromises()
    return wrapper
  }

  const notice = (wrapper: ReturnType<typeof mount>) => wrapper.find('[data-test="upload-allowance"]')

  // Vacuous against a notice that renders nothing; it pins that an unlimited service says nothing.
  it('renders nothing while uploads are not limited', async () => {
    const wrapper = await mountWith({ enabled: false, limit: null, remaining: null, availableAt: null })

    expect(notice(wrapper).exists()).toBe(false)
  })

  it('says how many uploads are left this hour', async () => {
    const wrapper = await mountWith({ enabled: true, limit: 5, remaining: 3, availableAt: null })

    expect(notice(wrapper).text()).toContain('3 of 5 uploads left this hour')
  })

  it('once none are left, says in minutes when the next upload is possible', async () => {
    const wrapper = await mountWith({ enabled: true, limit: 5, remaining: 0, availableAt: NOW.getTime() + 12 * 60_000 - 500 })

    expect(notice(wrapper).text()).toContain('You can upload again in 12 minutes')
  })

  it('counts down in seconds under a minute', async () => {
    const wrapper = await mountWith({ enabled: true, limit: 5, remaining: 0, availableAt: NOW.getTime() + 45_000 })
    vi.mocked(modpacks.get).mockResolvedValue({
      data: { enabled: true, limit: 5, remaining: 0, resetsAt: '2027-03-27T12:10:00Z', retryAfterSeconds: 600 }
    })

    expect(notice(wrapper).text()).toContain('in 45 seconds')
    await vi.advanceTimersByTimeAsync(44_000)
    expect(notice(wrapper).text()).toContain('in 1 second')
  })

  it('asks the server again once the time has come, and then offers uploads again', async () => {
    const wrapper = await mountWith({ enabled: true, limit: 5, remaining: 0, availableAt: NOW.getTime() + 2_000 })
    vi.mocked(modpacks.get).mockResolvedValueOnce({
      data: { enabled: true, limit: 5, remaining: 1, resetsAt: '2027-03-27T12:50:00Z', retryAfterSeconds: null }
    })

    await vi.advanceTimersByTimeAsync(1_000)
    expect(modpacks.get, 'asked before the time had come').not.toHaveBeenCalled()
    await vi.advanceTimersByTimeAsync(1_500)

    expect(modpacks.get).toHaveBeenCalledTimes(1)
    expect(modpacks.get).toHaveBeenCalledWith('upload/allowance')
    expect(notice(wrapper).text()).toContain('1 of 5 uploads left this hour')
  })

  it('a banned address is told until when its uploads are paused, not how many are left', async () => {
    const until = '2027-03-28T12:00:00Z'
    const wrapper = await mountWith({
      enabled: true, limit: 5, remaining: 5, availableAt: Date.parse(until), bannedUntil: until
    })

    expect(notice(wrapper).text()).toContain(`Uploads from this address are paused until ${formatInstant(until)}.`)
    expect(notice(wrapper).text()).not.toContain('uploads left')
  })

  it('a blacklisted address is told it may not upload, even with uploads unlimited, and nothing is asked again', async () => {
    const wrapper = await mountWith({ enabled: false, limit: null, remaining: null, availableAt: null, blacklisted: true })

    expect(notice(wrapper).exists(), 'the notice is hidden while uploads are unlimited').toBe(true)
    expect(notice(wrapper).text()).toContain('Uploads from this address are not accepted.')
    expect(notice(wrapper).text()).not.toContain('paused')

    await vi.advanceTimersByTimeAsync(60 * 60 * 1000)
    expect(modpacks.get, 'a permanent refusal was asked about on a timer').not.toHaveBeenCalled()
  })
})
