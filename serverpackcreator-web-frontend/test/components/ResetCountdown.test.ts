import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ResetCountdown from '@/components/ResetCountdown.vue'
import { settings } from '@/boot/axios'

// The countdown reads the settings store, which fetches through `@/boot/axios`; mocking that module keeps the
// network and the Quasar-only boot wrappers out, with a real Pinia store in between, as setting-store.test.js does.
vi.mock('@/boot/axios', () => ({
  settings: { get: vi.fn() }
}))

/** The browser's clock in every test, unless a test moves it. */
const CLIENT_NOW = new Date('2027-03-27T20:00:00Z')

/** A settings response carrying only what the countdown reads. */
function settingsResponse(fields: { resetEnabled?: boolean; nextReset?: string | null; serverTime?: string }) {
  return {
    data: {
      resetEnabled: fields.resetEnabled ?? true,
      nextReset: fields.nextReset ?? null,
      serverTime: fields.serverTime ?? CLIENT_NOW.toISOString()
    }
  }
}

/** An axios failure carrying [status], the shape the store's refresh rejects with. */
function failure(status: number) {
  return Object.assign(new Error(`Request failed with status code ${status}`), { response: { status } })
}

/**
 * The reset countdown in the main layout: shown only while the reset is enabled, counting against the server's clock,
 * warning in the final ten minutes, and fetching the settings again only once it reaches zero.
 */
describe('ResetCountdown', () => {
  beforeEach(() => {
    vi.useFakeTimers()
    vi.setSystemTime(CLIENT_NOW)
    setActivePinia(createPinia())
    vi.mocked(settings.get).mockReset()
  })

  afterEach(() => {
    vi.useRealTimers()
  })

  async function mountWith(response: ReturnType<typeof settingsResponse>) {
    vi.mocked(settings.get).mockResolvedValueOnce(response)
    const wrapper = mount(ResetCountdown)
    await flushPromises()
    return wrapper
  }

  const countdown = (wrapper: ReturnType<typeof mount>) => wrapper.find('[data-test="reset-countdown"]')

  it('renders nothing while the reset is disabled', async () => {
    const wrapper = await mountWith(settingsResponse({ resetEnabled: false, nextReset: '2027-03-27T21:00:00Z' }))

    expect(countdown(wrapper).exists()).toBe(false)
  })

  it('renders nothing while the reset is enabled but set never to run', async () => {
    const wrapper = await mountWith(settingsResponse({ resetEnabled: true, nextReset: null }))

    expect(countdown(wrapper).exists()).toBe(false)
  })

  it('counts down in hours, minutes and seconds', async () => {
    const wrapper = await mountWith(settingsResponse({ nextReset: '2027-03-27T21:02:03Z' }))

    expect(countdown(wrapper).text()).toContain('Reset in 1:02:03')
    await vi.advanceTimersByTimeAsync(1000)
    expect(countdown(wrapper).text()).toContain('Reset in 1:02:02')
  })

  it('drops the hours under an hour', async () => {
    const wrapper = await mountWith(settingsResponse({ nextReset: '2027-03-27T20:05:07Z' }))

    expect(countdown(wrapper).text()).toContain('Reset in 05:07')
  })

  it('counts against the server clock, not the browser clock', async () => {
    // The server is thirty minutes ahead of this browser, so half an hour is left, not a whole one.
    const wrapper = await mountWith(settingsResponse({
      nextReset: '2027-03-27T21:00:00Z',
      serverTime: '2027-03-27T20:30:00Z'
    }))

    expect(countdown(wrapper).text()).toContain('Reset in 30:00')
  })

  it('warns from ten minutes before the reset that an upload now will be lost', async () => {
    const wrapper = await mountWith(settingsResponse({ nextReset: '2027-03-27T20:10:01Z' }))

    expect(countdown(wrapper).text()).not.toContain('will be lost')
    await vi.advanceTimersByTimeAsync(1000)
    expect(countdown(wrapper).text()).toContain('Reset in 10:00: anything uploaded now will be lost')
  })

  it('does not fetch the settings again before it reaches zero', async () => {
    await mountWith(settingsResponse({ nextReset: '2027-03-27T22:00:00Z' }))

    await vi.advanceTimersByTimeAsync(60 * 60 * 1000)

    expect(settings.get).toHaveBeenCalledTimes(1)
  })

  it('at zero says it is resetting, fetches again after a delay, and backs off while the server answers 503', async () => {
    const wrapper = await mountWith(settingsResponse({ nextReset: '2027-03-27T20:00:02Z' }))

    await vi.advanceTimersByTimeAsync(2000)
    expect(countdown(wrapper).text()).toContain('Resetting')
    expect(settings.get).toHaveBeenCalledTimes(1)

    vi.mocked(settings.get).mockRejectedValueOnce(failure(503))
    await vi.advanceTimersByTimeAsync(5000)
    expect(settings.get).toHaveBeenCalledTimes(2)

    vi.mocked(settings.get).mockRejectedValueOnce(failure(503))
    await vi.advanceTimersByTimeAsync(5000)
    expect(settings.get, 'retried before the backoff doubled').toHaveBeenCalledTimes(2)
    await vi.advanceTimersByTimeAsync(5000)
    expect(settings.get).toHaveBeenCalledTimes(3)

    // Backed off to 20 s after the third 503; the answer is built when it is fetched, so its server time is current.
    vi.mocked(settings.get).mockImplementationOnce(() => Promise.resolve(settingsResponse({
      nextReset: '2027-03-28T20:00:00Z',
      serverTime: new Date(Date.now()).toISOString()
    })))
    await vi.advanceTimersByTimeAsync(20000)
    expect(settings.get).toHaveBeenCalledTimes(4)
    expect(countdown(wrapper).text()).not.toContain('Resetting')
    expect(countdown(wrapper).text()).toMatch(/Reset in 23:59:\d\d/)
  })

  it.each([
    ['a network failure without a response', new Error('Network Error')],
    ['a 500', failure(500)]
  ])('leaves "resetting" once the settings are fetched again after %s', async (_name, error) => {
    const wrapper = await mountWith(settingsResponse({ nextReset: '2027-03-27T20:00:02Z' }))
    await vi.advanceTimersByTimeAsync(2000)
    expect(countdown(wrapper).text(), 'precondition: the countdown is resetting').toContain('Resetting')

    vi.mocked(settings.get).mockRejectedValueOnce(error)
    await vi.advanceTimersByTimeAsync(5000)
    expect(settings.get).toHaveBeenCalledTimes(2)

    vi.mocked(settings.get).mockImplementationOnce(() => Promise.resolve(settingsResponse({
      nextReset: '2027-03-28T20:00:00Z',
      serverTime: new Date(Date.now()).toISOString()
    })))
    await vi.advanceTimersByTimeAsync(10000)

    expect(settings.get, 'the countdown never asked again').toHaveBeenCalledTimes(3)
    expect(countdown(wrapper).text()).not.toContain('Resetting')
  })
})
