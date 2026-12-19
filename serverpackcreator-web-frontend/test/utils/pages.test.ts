import { describe, expect, it, vi } from 'vitest'
import type { AxiosInstance } from 'axios'
import { everyPage, PAGE_SIZE } from '@/utils/pages'

type Params = Record<string, string | number>

/**
 * An API whose list route holds [total] rows and answers as the server does: one window of up to `size` rows after the
 * `after` cursor, the total in a header, and query-only links to the first window and, while rows remain, the next.
 */
function apiWith(total: number) {
  const get = vi.fn((_path: string, config?: { params?: Params }) => {
    const size = Number(config?.params?.size ?? PAGE_SIZE)
    const start = config?.params?.after === undefined ? 0 : Number(String(config.params.after).replace('cursor', '')) + 1
    const rows = Array.from({ length: Math.max(0, Math.min(size, total - start)) }, (_, i) => ({ id: 'row' + (start + i) }))
    const last = start + rows.length - 1
    const links = [`<?size=${size}>; rel="first"`]
    if (last + 1 < total) {
      links.push(`<?after=cursor${last}&size=${size}>; rel="next"`)
    }
    return Promise.resolve({ data: rows, headers: { 'x-total-count': String(total), link: links.join(', ') } })
  })
  return { api: { get } as unknown as AxiosInstance, get }
}

/** An API that answers every request with [answer]'s rows and headers. */
function apiAnswering(...answers: { data: unknown, headers: Record<string, string> }[]) {
  const get = vi.fn()
  answers.forEach(answer => get.mockResolvedValueOnce(answer))
  return { api: { get } as unknown as AxiosInstance, get }
}

const rows = (count: number, from = 0) => Array.from({ length: count }, (_, i) => ({ id: 'row' + (from + i) }))

describe('everyPage', () => {
  it('asks for the first window of 100 rows, then follows each next link until there is none', async () => {
    const { api, get } = apiWith(250)

    const read = await everyPage<{ id: string }>(api, 'all')

    expect(read.map(row => row.id)).toEqual(rows(250).map(row => row.id))
    expect(get.mock.calls.map(([path, config]) => [path, config?.params])).toEqual([
      ['all', { size: 100 }],
      ['all', { after: 'cursor99', size: '100' }],
      ['all', { after: 'cursor199', size: '100' }]
    ])
  })

  it('asks once for a list that fits one window, and once for an empty list', async () => {
    const small = apiWith(37)
    expect(await everyPage(small.api, 'all')).toHaveLength(37)
    expect(small.get).toHaveBeenCalledTimes(1)

    const empty = apiWith(0)
    expect(await everyPage(empty.api, 'all')).toEqual([])
    expect(empty.get).toHaveBeenCalledTimes(1)
  })

  it('passes on every parameter the next link names, and asks the same path', async () => {
    const { api, get } = apiAnswering(
      { data: rows(100), headers: { link: '<?size=100>; rel="first", <?after=abc-_&size=100&mark=x%20y>; rel="next"' } },
      { data: rows(5, 100), headers: { link: '<?size=100&mark=x%20y>; rel="first"' } }
    )

    expect(await everyPage(api, 'events/modpack/42')).toHaveLength(105)
    expect(get.mock.calls[1]).toEqual(['events/modpack/42', { params: { after: 'abc-_', size: '100', mark: 'x y' } }])
  })

  it('finds the next link when a link holds a comma, which RFC 8288 allows inside the brackets', async () => {
    const { api, get } = apiAnswering(
      { data: rows(100), headers: { link: '<?size=100&x=a,b>; rel="first", <?after=c&size=100&x=a,b>; rel="next"' } },
      { data: rows(5, 100), headers: { link: '<?size=100&x=a,b>; rel="first"' } }
    )

    expect(await everyPage(api, 'all')).toHaveLength(105)
    expect(get.mock.calls[1]).toEqual(['all', { params: { after: 'c', size: '100', x: 'a,b' } }])
  })

  it('takes an answer without links and within its total as the whole list', async () => {
    const withTotal = apiAnswering({ data: rows(37), headers: { 'x-total-count': '37' } })
    expect(await everyPage(withTotal.api, 'all')).toHaveLength(37)

    const withoutTotal = apiAnswering({ data: rows(150), headers: {} })
    expect(await everyPage(withoutTotal.api, 'all')).toHaveLength(150)
  })

  /** A proxy that strips the Link header leaves no way to the next window, which must not pass for the whole list. */
  it('fails when an answer without links holds fewer rows than its total', async () => {
    const { api } = apiAnswering({ data: rows(100), headers: { 'x-total-count': '250' } })

    await expect(everyPage(api, 'all')).rejects.toThrow('all named 250 rows but no link to the rest')
  })

  it('fails on a next link that is not query-only, rather than ask a URL the API did not mean', async () => {
    const { api } = apiAnswering({ data: rows(100), headers: { link: '<https://elsewhere.example/all?after=x>; rel="next"' } })

    await expect(everyPage(api, 'all')).rejects.toThrow('not query-only')
  })

  it('fails on a next link it has followed before, rather than loop', async () => {
    const again = { data: rows(100), headers: { link: '<?after=same&size=100>; rel="next"' } }
    const { api, get } = apiAnswering(again, again, again)

    await expect(everyPage(api, 'all')).rejects.toThrow('repeated')
    expect(get).toHaveBeenCalledTimes(2)
  })

  it('answers no rows for an answer that is not a list', async () => {
    const { api } = apiAnswering({ data: { error: 'x' }, headers: {} })

    expect(await everyPage(api, 'all')).toEqual([])
  })
})
