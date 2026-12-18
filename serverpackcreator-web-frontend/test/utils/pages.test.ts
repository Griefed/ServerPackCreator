import { describe, expect, it, vi } from 'vitest'
import type { AxiosInstance } from 'axios'
import { everyPage, MAX_PAGES_WITHOUT_TOTAL, PAGE_SIZE } from '@/utils/pages'

/** An API whose list route holds [total] rows and answers one page as the server does, with the total in a header. */
function apiWith(total: number, rowAt: (index: number) => { id: string } = index => ({ id: 'row' + index })) {
  const get = vi.fn((_path: string, config?: { params?: { page?: number, size?: number } }) => {
    const page = config?.params?.page ?? 0
    const size = config?.params?.size ?? PAGE_SIZE
    const rows = Array.from({ length: Math.max(0, Math.min(size, total - page * size)) }, (_, i) => rowAt(page * size + i))
    return Promise.resolve({ data: rows, headers: { 'x-total-count': String(total) } })
  })
  return { api: { get } as unknown as AxiosInstance, get }
}

describe('everyPage', () => {
  it('asks for one page of 100 rows at a time until it has the total', async () => {
    const { api, get } = apiWith(250)

    const rows = await everyPage(api, 'all')

    expect(rows).toHaveLength(250)
    expect(get.mock.calls.map(([, config]) => config?.params)).toEqual([
      { page: 0, size: 100 }, { page: 1, size: 100 }, { page: 2, size: 100 }
    ])
  })

  it('stops at a short page, and asks once for a collection that fits one page', async () => {
    const { api, get } = apiWith(37)

    expect(await everyPage(api, 'all')).toHaveLength(37)
    expect(get).toHaveBeenCalledTimes(1)
  })

  it('takes a response without a total as the whole list, as a server before paging answered', async () => {
    const get = vi.fn(() => Promise.resolve({ data: Array.from({ length: 150 }, (_, i) => ({ id: 'row' + i })), headers: {} }))

    const rows = await everyPage({ get } as unknown as AxiosInstance, 'all')

    expect(rows).toHaveLength(150)
    expect(get).toHaveBeenCalledTimes(1)
  })

  /** A server that pages as it should but whose total does not reach the page, stripped by a proxy say. */
  function pagingWithoutTotal(total: number, header?: string) {
    const get = vi.fn((_path: string, config?: { params?: { page?: number, size?: number } }) => {
      const page = config?.params?.page ?? 0
      const rows = Array.from({ length: Math.max(0, Math.min(PAGE_SIZE, total - page * PAGE_SIZE)) }, (_, i) => ({ id: 'row' + (page * PAGE_SIZE + i) }))
      return Promise.resolve({ data: rows, headers: header === undefined ? {} : { 'x-total-count': header } })
    })
    return { api: { get } as unknown as AxiosInstance, get }
  }

  it('walks on without a total until a page comes back short', async () => {
    const { api, get } = pagingWithoutTotal(250)

    expect(await everyPage(api, 'all')).toHaveLength(250)
    expect(get).toHaveBeenCalledTimes(3)
  })

  it('reads an empty or unreadable total as no total', async () => {
    for (const header of ['', ' ', 'many']) {
      const { api } = pagingWithoutTotal(250, header)

      expect(await everyPage(api, 'all'), `header '${header}'`).toHaveLength(250)
    }
  })

  it('ends a walk without a total at two pages in a row that repeat the page before, as a server that ignores the page answers', async () => {
    const get = vi.fn(() => Promise.resolve({ data: Array.from({ length: PAGE_SIZE }, (_, i) => ({ id: 'row' + i })), headers: {} }))

    expect(await everyPage({ get } as unknown as AxiosInstance, 'all')).toHaveLength(PAGE_SIZE)
    expect(get).toHaveBeenCalledTimes(3)
  })

  it('fails rather than answer part of a list that runs past the page limit without a total', async () => {
    let next = 0
    const get = vi.fn(() => Promise.resolve({ data: Array.from({ length: PAGE_SIZE }, () => ({ id: 'row' + next++ })), headers: {} }))

    await expect(everyPage({ get } as unknown as AxiosInstance, 'all')).rejects.toThrow(String(MAX_PAGES_WITHOUT_TOTAL))
    expect(get).toHaveBeenCalledTimes(MAX_PAGES_WITHOUT_TOTAL)
  })

  it('ends a walk at two pages in a row that repeat the page before even when a total is named, as a server that ignores the page answers', async () => {
    const get = vi.fn(() => Promise.resolve({
      data: Array.from({ length: PAGE_SIZE }, (_, i) => ({ id: 'row' + i })),
      headers: { 'x-total-count': '1000000' }
    }))

    expect(await everyPage({ get } as unknown as AxiosInstance, 'all')).toHaveLength(PAGE_SIZE)
    expect(get).toHaveBeenCalledTimes(3)
  })

  it('keeps every row that has no id, with a total and without one, since a page of them is never a repeat', async () => {
    for (const header of [undefined, '350']) {
      const get = vi.fn((_path: string, config?: { params?: { page?: number } }) => {
        const page = config?.params?.page ?? 0
        const rows = Array.from({ length: Math.max(0, Math.min(PAGE_SIZE, 350 - page * PAGE_SIZE)) }, (_, i) => ({ name: 'row' + (page * PAGE_SIZE + i) }))
        return Promise.resolve({ data: rows, headers: header === undefined ? {} : { 'x-total-count': header } })
      })

      expect(await everyPage({ get } as unknown as AxiosInstance, 'all'), `total ${header}`).toHaveLength(350)
      expect(get, `total ${header}`).toHaveBeenCalledTimes(4)
    }
  })

  /** The rows of a 250-row list that a walk never read, when [burstRows] new rows arrive at its head before request [atCall]. */
  async function unreadAfterBurst(burstRows: number, atCall: number) {
    const original = Array.from({ length: 250 }, (_, i) => ({ id: 'row' + i }))
    const burst = Array.from({ length: burstRows }, (_, i) => ({ id: 'new' + i }))
    let listed = original
    let calls = 0
    const get = vi.fn((_path: string, config?: { params?: { page?: number } }) => {
      if (calls++ === atCall) {
        listed = [...burst, ...original]
      }
      const page = config?.params?.page ?? 0
      return Promise.resolve({
        data: listed.slice(page * PAGE_SIZE, page * PAGE_SIZE + PAGE_SIZE),
        headers: { 'x-total-count': String(listed.length) }
      })
    })

    const rows = await everyPage({ get } as unknown as AxiosInstance, 'all')

    return original.filter(row => !rows.some(seen => seen.id === row.id))
  }

  it('walks on past one page that repeats the page before, as a burst of exactly one page of new rows makes', async () => {
    expect(await unreadAfterBurst(PAGE_SIZE, 1), 'rows the walk never read').toEqual([])
  })

  it('walks on past pages of rows already read, as a burst of several pages of new rows pushes them along', async () => {
    expect(await unreadAfterBurst(2 * PAGE_SIZE, 2), 'rows the walk never read').toEqual([])
  })

  it('keeps a row once that a newer one pushed onto the next page while the pages were walked', async () => {
    let added = false
    const get = vi.fn((_path: string, config?: { params?: { page?: number } }) => {
      const page = config?.params?.page ?? 0
      const base = Array.from({ length: 150 }, (_, i) => ({ id: 'row' + i }))
      const listed = added ? [{ id: 'newest' }, ...base] : base
      added = true
      return Promise.resolve({ data: listed.slice(page * 100, page * 100 + 100), headers: { 'x-total-count': String(listed.length) } })
    })

    const rows = await everyPage({ get } as unknown as AxiosInstance, 'all')

    expect(rows.map(row => row.id).filter(id => id === 'row99')).toHaveLength(1)
    expect(new Set(rows.map(row => row.id)).size).toBe(rows.length)
  })

  it('passes a failed page on to its caller', async () => {
    const get = vi.fn(() => Promise.reject(new Error('Network Error')))

    await expect(everyPage({ get } as unknown as AxiosInstance, 'all')).rejects.toThrow('Network Error')
  })
})
