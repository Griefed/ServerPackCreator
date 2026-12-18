import type { AxiosInstance } from 'axios'

/** The most rows the server answers a list route with, and so the size every page is asked for. */
export const PAGE_SIZE = 100

/** How many pages a walk without a total takes before it gives up, rather than loop on a list that never ends. */
export const MAX_PAGES_WITHOUT_TOTAL = 1000

/**
 * Every row of the list route [path] on [api], asked for one page of [PAGE_SIZE] rows at a time, since the server answers
 * no more at once. The walk ends at a short page, or once the rows reach the total the server names in `X-Total-Count`.
 *
 * Without a readable total, a full page goes on to the next one. A page that adds no row ends the walk, as does an
 * answer longer than a page: that is a server that ignores the page, which answered the whole list. A walk that runs
 * past [MAX_PAGES_WITHOUT_TOTAL] pages fails rather than answer part of the list.
 *
 * A row that a newer one pushed onto the next page while the pages were walked is kept once, by its id.
 */
export async function everyPage<T extends { id?: unknown }>(api: AxiosInstance, path: string): Promise<T[]> {
  const rows: T[] = []
  const seen = new Set<unknown>()
  for (let page = 0; ; page++) {
    const response = await api.get(path, { params: { page, size: PAGE_SIZE } })
    const batch: T[] = Array.isArray(response.data) ? response.data : []
    let added = 0
    for (const row of batch) {
      if (row.id === undefined || !seen.has(row.id)) {
        seen.add(row.id)
        rows.push(row)
        added++
      }
    }
    if (batch.length < PAGE_SIZE) {
      return rows
    }
    const total = totalOf(response.headers?.['x-total-count'])
    if (total !== undefined) {
      if (page + 1 >= Math.ceil(total / PAGE_SIZE)) {
        return rows
      }
    } else if (batch.length > PAGE_SIZE || added === 0) {
      return rows
    } else if (page + 1 >= MAX_PAGES_WITHOUT_TOTAL) {
      throw new Error(`${path} named no total and ran past ${MAX_PAGES_WITHOUT_TOTAL} pages, so not all of it was read.`)
    }
  }
}

/** The total an `X-Total-Count` header names, or `undefined` when it names none: absent, empty or not a whole number. */
function totalOf(header: unknown): number | undefined {
  const text = typeof header === 'number' ? String(header) : typeof header === 'string' ? header.trim() : ''
  return /^\d+$/.test(text) ? Number(text) : undefined
}
