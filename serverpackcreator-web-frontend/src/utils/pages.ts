import type { AxiosInstance } from 'axios'

/** The most rows the server answers a list route with, and so the size every page is asked for. */
export const PAGE_SIZE = 100

/** How many pages a walk without a total takes before it gives up, rather than loop on a list that never ends. */
export const MAX_PAGES_WITHOUT_TOTAL = 1000

/** How many pages in a row that each hold exactly the rows of the page before end a walk. */
const REPEATED_PAGES = 2

/**
 * Every row of the list route [path] on [api], asked for one page of [PAGE_SIZE] rows at a time, since the server
 * answers no more at once. The walk ends at a short page, once the pages cover the total the server names in
 * `X-Total-Count`, or at [REPEATED_PAGES] pages in a row that each hold exactly the rows of the page before, which is a
 * server that ignores the page. A correct server repeats a page only when the rows ahead of it grow by exactly one page
 * between two requests, as a burst of new rows does, so only two such bursts back to back end its walk early. A page
 * holding a row without an id is never a repeat.
 *
 * Without a readable total, a full page goes on to the next one, and an answer longer than a page, the whole list from a
 * server that ignores the page, ends the walk. Such a walk fails past [MAX_PAGES_WITHOUT_TOTAL] pages rather than answer
 * part of the list.
 *
 * A row that a newer one pushed onto the next page while the pages were walked is kept once, by its id. A row deleted
 * from the pages already read moves one row of the next page onto them, and the walk misses that row until the next
 * load.
 */
export async function everyPage<T extends { id?: unknown }>(api: AxiosInstance, path: string): Promise<T[]> {
  const rows: T[] = []
  const seen = new Set<unknown>()
  let idsOfPageBefore = new Set<unknown>()
  let repeatedPages = 0
  for (let page = 0; ; page++) {
    const response = await api.get(path, { params: { page, size: PAGE_SIZE } })
    const batch: T[] = Array.isArray(response.data) ? response.data : []
    for (const row of batch) {
      if (row.id === undefined || !seen.has(row.id)) {
        seen.add(row.id)
        rows.push(row)
      }
    }
    const ids = new Set(batch.map(row => row.id))
    const repeatsPageBefore = ids.size === idsOfPageBefore.size &&
      batch.every(row => row.id !== undefined && idsOfPageBefore.has(row.id))
    repeatedPages = repeatsPageBefore ? repeatedPages + 1 : 0
    idsOfPageBefore = ids
    if (batch.length < PAGE_SIZE || repeatedPages >= REPEATED_PAGES) {
      return rows
    }
    const total = totalOf(response.headers?.['x-total-count'])
    if (total !== undefined) {
      if (page + 1 >= Math.ceil(total / PAGE_SIZE)) {
        return rows
      }
    } else if (batch.length > PAGE_SIZE) {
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
