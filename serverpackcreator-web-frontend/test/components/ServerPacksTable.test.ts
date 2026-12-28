import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { Notify, Quasar } from 'quasar'
import ServerPacksTable from '@/components/ServerPacksTable.vue'
import { serverpacks } from '@/boot/axios'

vi.mock('@/boot/axios', () => ({
  modpacks: { get: vi.fn(() => Promise.resolve({ data: { serverPacks: [] } })) },
  serverpacks: {
    get: vi.fn(() => Promise.resolve({ data: {} })),
    post: vi.fn(() => Promise.resolve({ data: {} }))
  }
}))

/**
 * Pins how the server-pack table casts a vote. The backend takes a vote as POST only and refuses a GET, which any
 * page could send from a visitor's browser, so the method is a contract rather than a detail. The table's cells
 * stay untested by design; the vote is reached through the component instance.
 */
describe('ServerPacksTable', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('casts a vote with POST, never with GET', async () => {
    const wrapper = mount(ServerPacksTable, {
      props: { id: 'modpack1' },
      global: { plugins: [[Quasar, { plugins: { Notify } }]] }
    })
    await flushPromises()

    wrapper.vm.voteServerPack('serverpack1', 'up')
    await flushPromises()

    expect(serverpacks.post).toHaveBeenCalledWith('vote/serverpack1&up')
    expect(serverpacks.get).not.toHaveBeenCalled()
  })
})
