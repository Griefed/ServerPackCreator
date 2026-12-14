import { describe, expect, it, vi } from 'vitest'
import type { AxiosInstance } from 'axios'
import { everyPage, PAGE_SIZE } from '@/utils/pages'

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
