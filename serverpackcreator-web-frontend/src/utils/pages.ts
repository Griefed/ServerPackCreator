import type { AxiosInstance } from 'axios'

/** The most rows the server answers a list route with, and so the size every page is asked for. */
export const PAGE_SIZE = 100

/**
 * Every row of the list route [path] on [api], asked for one page of [PAGE_SIZE] rows at a time, since the server answers
 * no more at once: until the rows reach the total the server names in `X-Total-Count`, or a page comes back short. A
 * response without that header is the whole list, as a server before paging answered. A row that a newer one pushed onto
 * the next page while the pages were walked is kept once, by its id.
 */
export async function everyPage<T extends { id?: unknown }>(api: AxiosInstance, path: string): Promise<T[]> {
  const rows: T[] = []
  const seen = new Set<unknown>()
  for (let page = 0; ; page++) {
    const response = await api.get(path, { params: { page, size: PAGE_SIZE } })
    const batch: T[] = Array.isArray(response.data) ? response.data : []
    for (const row of batch) {
      if (row.id === undefined || !seen.has(row.id)) {
        seen.add(row.id)
        rows.push(row)
      }
    }
    const total = Number(response.headers?.['x-total-count'])
    const pages = Number.isFinite(total) ? Math.ceil(total / PAGE_SIZE) : 1
    if (batch.length < PAGE_SIZE || page + 1 >= pages) {
      return rows
    }
  }
}
