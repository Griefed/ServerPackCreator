import type { AxiosInstance } from 'axios'

/** The most rows the server answers a list route with, and so the size the first window is asked for. */
export const PAGE_SIZE = 100

/**
 * Every row of the list route [path] on [api]. It asks for the first window of [PAGE_SIZE] rows, then follows each
 * answer's `rel="next"` link until an answer has none. The server pages by key, so a row added or deleted during the
 * walk moves no other row: none is read twice or missed, and a row added during the walk is read on the next load.
 *
 * The links are query-only, so their parameters are asked of the same [path]. An answer without any link is the whole
 * list, unless it holds fewer rows than its `X-Total-Count`, which means a proxy stripped the links and the walk fails
 * rather than answer part of the list. So does a next link that is not query-only, or one already followed.
 */
export async function everyPage<T>(api: AxiosInstance, path: string): Promise<T[]> {
  const rows: T[] = []
  const followed = new Set<string>()
  let params: Record<string, string | number> = { size: PAGE_SIZE }
  for (;;) {
    const response = await api.get(path, { params })
    const batch: T[] = Array.isArray(response.data) ? response.data : []
    rows.push(...batch)
    const header = response.headers?.link
    const next = typeof header === 'string' ? nextOf(header) : undefined
    if (next === undefined) {
      const total = totalOf(response.headers?.['x-total-count'])
      if (typeof header !== 'string' && total !== undefined && rows.length < total) {
        throw new Error(`${path} named ${total} rows but no link to the rest, so not all of it was read.`)
      }
      return rows
    }
    if (!next.startsWith('?')) {
      throw new Error(`${path} linked its next rows at ${next}, which is not query-only.`)
    }
    if (followed.has(next)) {
      throw new Error(`${path} repeated its next link ${next}, so the walk would not end.`)
    }
    followed.add(next)
    params = Object.fromEntries(new URLSearchParams(next.slice(1)))
  }
}

/**
 * The target of the `rel="next"` link in an RFC 8288 `Link` header, or `undefined` when it names none. Read link by
 * link from the brackets, since a target may hold a comma.
 */
function nextOf(header: string): string | undefined {
  for (const match of header.matchAll(/<([^>]*)>\s*;\s*rel="?([^",;]*)"?/g)) {
    if (match[2] === 'next') {
      return match[1]
    }
  }
  return undefined
}

/** The total an `X-Total-Count` header names, or `undefined` when it names none: absent, empty or not a whole number. */
function totalOf(header: unknown): number | undefined {
  const text = typeof header === 'number' ? String(header) : typeof header === 'string' ? header.trim() : ''
  return /^\d+$/.test(text) ? Number(text) : undefined
}
