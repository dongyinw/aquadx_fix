import { derived, get, writable } from "svelte/store"
import { ANNOUNCEMENTS } from "./sdk"
import type { Announcement, AnnouncementLevel } from "./sdk"

const LEGACY_KEY = "mikunet-announcement-dismissed"
const LIST_KEY = "mikunet-announcements-dismissed"

export interface NoticeItem {
  key: string
  id: number | "legacy"
  title: string
  content: string
  level: AnnouncementLevel
  startDate: string
  endDate: string
  updatedAt: string
  unread: boolean
}

function readLegacyDismissed(): string {
  try { return localStorage.getItem(LEGACY_KEY) ?? "" } catch { return "" }
}

function readListDismissed(): string[] {
  try {
    const parsed = JSON.parse(localStorage.getItem(LIST_KEY) ?? "[]")
    return Array.isArray(parsed) ? parsed : []
  } catch {
    return []
  }
}

/** Legacy single-line notice read from /announcement.txt, still shown when the file has text. */
export const ANNOUNCEMENT = writable("")

/** Notices managed in the admin console that are currently active. */
export const ANNOUNCEMENT_LIST = writable<Announcement[]>([])

const dismissedLegacy = writable<string>(readLegacyDismissed())
const dismissedList = writable<string[]>(readListDismissed())

/** Controls visibility of the popup announcement center modal. */
export const announcementModalOpen = writable(false)

/** Normalized list of all active announcements with read/unread state. */
export const ALL_NOTICES = derived(
  [ANNOUNCEMENT_LIST, ANNOUNCEMENT, dismissedList, dismissedLegacy],
  ([$list, $legacy, $dismissedList, $dismissedLegacy]): NoticeItem[] => {
    const items: NoticeItem[] = $list.map(item => {
      const key = `${item.id}:${item.updatedAt}`
      return {
        key,
        id: item.id,
        title: item.title,
        content: item.content,
        level: item.level ?? "info",
        startDate: item.startDate ?? "",
        endDate: item.endDate ?? "",
        updatedAt: item.updatedAt ?? "",
        unread: !$dismissedList.includes(key),
      }
    })
    const legacyText = $legacy.trim()
    if (legacyText) {
      items.push({
        key: `legacy:${legacyText}`,
        id: "legacy",
        title: "",
        content: legacyText,
        level: "info",
        startDate: "",
        endDate: "",
        updatedAt: "",
        unread: $dismissedLegacy !== legacyText,
      })
    }
    return items
  }
)

export const UNREAD_NOTICES = derived(ALL_NOTICES, $all => $all.filter(item => item.unread))

export function openAnnouncementModal() {
  announcementModalOpen.set(true)
}

export function closeAnnouncementModal() {
  announcementModalOpen.set(false)
}

export function markNoticeRead(item: NoticeItem) {
  if (item.id === "legacy") {
    dismissedLegacy.set(item.content)
    try { localStorage.setItem(LEGACY_KEY, item.content) } catch {}
    return
  }
  dismissedList.update(list => {
    if (list.includes(item.key)) return list
    const next = [...list, item.key].slice(-50)
    try { localStorage.setItem(LIST_KEY, JSON.stringify(next)) } catch {}
    return next
  })
}

export function markAllNoticesRead() {
  const all = get(ALL_NOTICES)
  const nextKeys = new Set(get(dismissedList))
  for (const item of all) {
    if (item.id === "legacy") {
      dismissedLegacy.set(item.content)
      try { localStorage.setItem(LEGACY_KEY, item.content) } catch {}
    } else {
      nextKeys.add(item.key)
    }
  }
  const merged = Array.from(nextKeys).slice(-50)
  dismissedList.set(merged)
  try { localStorage.setItem(LIST_KEY, JSON.stringify(merged)) } catch {}
}

export async function refreshAnnouncements() {
  await ANNOUNCEMENTS.list().then(list => ANNOUNCEMENT_LIST.set(list)).catch(() => {})
}

// Fetch notices asynchronously without blocking app bootstrap.
void (async () => {
  try {
    const r = await fetch("/announcement.txt")
    if (!r.ok) return
    ANNOUNCEMENT.set(await r.text())
  } catch {}
})()

void refreshAnnouncements()
