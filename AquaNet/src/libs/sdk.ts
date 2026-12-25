import { AQUA_HOST, DATA_HOST } from './config'
import type {
  AllMusic,
  Card,
  CardSummary,
  GenericGamePlaylog,
  GenericGameSummary,
  GenericRanking,
  TrendEntry,
  MikuNetUser, GameOption, AdminCardDetail, AdminCardSummary,
  UserBox,
  UserItem,
  Dict,
  GameUserOption
  , AdminUserSummary, AdminUserDetail, MagicalPassState, ClaimStatus, ClaimLogEntry
} from './generalTypes'
import type { GameName } from './scoring'

interface ExtReqInit extends RequestInit {
  params?: { [index: string]: string }
  json?: any
}

/**
 * Modify a fetch url
 *
 * @param input Fetch url input
 * @param callback Callback for modification
 */
export function reconstructUrl(input: URL | RequestInfo, callback: (url: URL) => URL | void): RequestInfo | URL {
  let u = new URL((input instanceof Request) ? input.url : input)
  const result = callback(u)
  if (result) u = result
  if (input instanceof Request) {
    // @ts-ignore
    return { url: u, ...input }
  }
  return u
}

/**
 * Fetch with url parameters
 */
export function fetchWithParams(input: URL | RequestInfo, init?: ExtReqInit): Promise<Response> {
  return fetch(reconstructUrl(input, u => {
    u.search = new URLSearchParams(init?.params ?? {}).toString()
  }), init)
}

/**
 * Do something with the response when it's not ok
 *
 * @param res Response object
 */
async function ensureOk(res: Response) {
  if (!res.ok) {
    const text = await res.text()
    console.error(`${res.status}: ${text}`)

    // If 400 invalid token is caught, should invalidate the token and redirect to signin
    if (text === 'Invalid token') {
      localStorage.removeItem('token')
      window.location.href = '/'
    }

    // Try to parse as json
    let json
    try {
      json = JSON.parse(text)
    } catch (e) {
      throw new Error(text)
    }
    if (json.error) throw new Error(json.error)
  }
}

/**
 * Post to an endpoint and return the response in JSON while doing error checks
 * and handling token (and token expiry) automatically.
 *
 * @param endpoint The endpoint to post to (e.g., '/pull')
 * @param params An object containing the request body or any necessary parameters
 * @param init Additional fetch/init configuration
 * @returns The JSON response from the server
 */
export async function post(endpoint: string, params: Dict = {}, init?: ExtReqInit): Promise<any> {
  return postHelper(endpoint, params, init).then(async response => {
    const contentType = response.headers.get('content-type') ?? ''
    if (!contentType.toLowerCase().includes('json'))
      throw new Error('API ' + endpoint + ' returned ' + (contentType || 'an unknown content type') + ' instead of JSON. Check VITE_AQUA_HOST.')
    return response.json()
  })
}

async function fetchJson<T>(url: string): Promise<T> {
  const response = await fetch(url)
  const contentType = response.headers.get('content-type') ?? ''
  if (!response.ok || !contentType.toLowerCase().includes('json'))
    throw new Error('Data request returned ' + response.status + ' ' + (contentType || 'an unknown content type') + ' instead of JSON. Check VITE_DATA_HOST: ' + url)
  return response.json()
}

/**
 * Actual impl of post(). This does not return JSON but returns response object.
 */
async function postHelper(endpoint: string, params: Dict = {}, init?: ExtReqInit): Promise<any> {
  // Add token if exists
  const token = localStorage.getItem('token')
  if (token && !('token' in params)) params = { ...(params ?? {}), token }

  if (init?.json) {
    init.body = JSON.stringify(init.json)
    init.headers = { 'Content-Type': 'application/json', ...init.headers }
    init.json = undefined
  }

  const res = await fetchWithParams(AQUA_HOST + endpoint, { method: 'POST', params, ...init })
    .catch(e => { console.error(e); throw new Error("Network error") })
  await ensureOk(res)

  return res
}

const decoder = new TextDecoder()

/**
 * Post with a stream response. Similar to post(), but the response will stream messages to onChunk.
 */
export async function postStream(endpoint: string, params: Dict = {}, onChunk: (data: any) => void, init?: ExtReqInit): Promise<void> {
  const res = await postHelper(endpoint, params, init)
  if (!res.body) {
    console.error('Response body is not a stream')
    return
  }

  // The response body is a ReadableStream. We'll read chunks as they arrive.
  const reader = res.body?.getReader()
  if (!reader) return
  let buffer = ''

  try {
    while (true) {
      const { done, value } = await reader.read()
      if (done) break

      // Decode any new data, parse full lines, keep the rest in buffer
      buffer += decoder.decode(value, { stream: true })
      let fullLines = buffer.split('\n')
      buffer = fullLines.pop() ?? ''

      for (const line of fullLines) {
        if (!line.trim()) continue // skip empty lines
        onChunk(JSON.parse(line))
      }
    }

    // If there's leftover data in 'buffer' after stream ends, parse
    if (buffer.trim())
      onChunk(JSON.parse(buffer.trim()))

  } finally {
    reader.releaseLock()
  }
}

/**
 * aqua.net.UserRegistrar
 *
 * @param user
 */
async function register(user: { username: string, email: string, password: string, turnstile: string }) {
  return await post('/api/v2/user/register', user)
}

async function login(user: { email: string, password: string, turnstile: string }) {
  const data = await post('/api/v2/user/login', user)

  // Put token into local storage
  localStorage.setItem('token', data.token)
}

async function resetPassword(user: { email: string, turnstile: string }) {
  return await post('/api/v2/user/reset-password', user)
}

async function changePassword(user: { token: string, password: string }) {
  return await post('/api/v2/user/change-password', user)
}

const isLoggedIn = () => !!localStorage.getItem('token')
const ensureLoggedIn = () => !isLoggedIn() && (window.location.href = '/')
const logout = () => {
  localStorage.removeItem('token')
  window.location.replace('/')
}

export const USER = {
  register,
  login,
  logout,
  resetPassword,
  changePassword,
  confirmEmail: (token: string) =>
    post('/api/v2/user/confirm-email', { token }),
  me: (): Promise<MikuNetUser> => {
    ensureLoggedIn()
    return post('/api/v2/user/me', {})
  },
  accessStatus: (): Promise<{ banState: number, blocked: boolean }> =>
    post('/api/v2/user/access-status', {}),
  mai2PassStatus: (cardId: string): Promise<MagicalPassState> =>
    post('/api/v2/user/mai2-pass/status', { cardId }),
  mai2PassPurchase: (cardId: string, passTypeId: number, passPackId: number, passCharaId: number) =>
    post('/api/v2/user/mai2-pass/purchase', { cardId, passTypeId, passPackId, passCharaId }),
  mai2ClaimStatus: (cardId: string): Promise<ClaimStatus> =>
    post('/api/v2/user/mai2-claim/status', { cardId }),
  mai2ClaimMile: (cardId: string, point: number): Promise<ClaimStatus> =>
    post('/api/v2/user/mai2-claim/mile', { cardId, point }),
  mai2ClaimScore: (cardId: string, musicId: number, level: number, achievement: number, deluxscore: number, comboStatus: number, syncStatus: number): Promise<ClaimStatus> =>
    post('/api/v2/user/mai2-claim/score', { cardId, musicId, level, achievement, deluxscore, comboStatus, syncStatus }),
  keychips: (): Promise<string[]> =>
    post('/api/v2/user/keychip', {}).then(it => it.keychips),
  addKeychip: (keychipId: string): Promise<string> =>
    post('/api/v2/user/keychip/add', { keychipId }).then(it => it.keychipId),
  deleteKeychip: (keychipId: string) =>
    post('/api/v2/user/keychip/delete', { keychipId }),
  setting: (key: string, value: string) =>
    post('/api/v2/user/setting', { key: key === 'password' ? 'pwHash' : key, value }),
  uploadPfp: (file: File) => {
    const formData = new FormData()
    formData.append('file', file)
    return post('/api/v2/user/upload-pfp', { }, { method: 'POST', body: formData })
  },
  isLoggedIn,
  ensureLoggedIn,
  changeRegion: (regionId: number) =>
    post('/api/v2/user/change-region', { regionId }),
}

export interface AdminAnalytics {
  from: string; to: string; totalPlays: number; players: number; guestPlayers: number;
  averageAchievement: number; achievementRate: number;
  newPlayers: number; days: number;
  trend: { date: string; plays: number; players: number; guestPlayers: number; newPlayers: number; averageAchievement: number }[];
  hours: { hour: number; plays: number }[];
  ranking: { rank: number; musicId: number; plays: number; averageAchievement: number }[];
}

/** One player who played on a given day, with the in-game user ID. */
export interface AnalyticsDayPlayer {
  userId: number; userName: string; guest: boolean; plays: number;
  averageAchievement: number; firstPlay: string; lastPlay: string;
}

export const ADMIN = {
  resetGameName: (auId: number, game: string): Promise<{ success: boolean, userName: string }> => post('/api/v2/admin/user/game-reset-name', { auId, game }),
  resetMai2Icon: (auId: number): Promise<{ success: boolean }> => post('/api/v2/admin/user/mai2-reset-icon', { auId }),
  resetMai2CustomPortrait: (auId: number): Promise<{ success: boolean }> => post('/api/v2/admin/user/mai2-reset-custom-portrait', { auId }),
  claimLog: (): Promise<ClaimLogEntry[]> => post('/api/v2/user/mai2-claim/admin/log', {}),
  analyticsDay: (date: string): Promise<AnalyticsDayPlayer[]> => post('/api/v2/admin/analytics/day', { date }),
  analytics: (from = "", to = ""): Promise<AdminAnalytics> => post('/api/v2/admin/analytics', { ...(from ? { from } : {}), ...(to ? { to } : {}) }),
  users: (query: string, regFrom = "", regTo = ""): Promise<AdminUserSummary[]> =>
    post('/api/v2/admin/users', { query, ...(regFrom ? { regFrom } : {}), ...(regTo ? { regTo } : {}) }),
  cards: (query: string, regFrom = "", regTo = ""): Promise<AdminCardSummary[]> =>
    post('/api/v2/admin/cards', { query, ...(regFrom ? { regFrom } : {}), ...(regTo ? { regTo } : {}) }),
  user: (auId: number): Promise<AdminUserDetail> =>
    post('/api/v2/admin/user', { auId }),
  card: (cardId: number): Promise<AdminCardDetail> =>
    post('/api/v2/admin/card', { cardId }),
  setProfile: (auId: number, field: string, value: string | boolean) =>
    post('/api/v2/admin/user/profile-set', { auId, field, value: String(value) }),
  resetPassword: (auId: number, password: string): Promise<{ success: boolean }> =>
    post('/api/v2/admin/user/password-reset', { auId }, { json: { password } }),
  setGameProfile: (auId: number, game: string, field: string, value: string | number) =>
    post('/api/v2/admin/user/game-profile-set', { auId, game, field, value: String(value) }),
  setCardGameProfile: (cardId: number, game: string, field: string, value: string | number) =>
    post('/api/v2/admin/card/game-profile-set', { cardId, game, field, value: String(value) }),
  grantItem: (auId: number, game: string, itemKind: number, itemId: number, amount: number) =>
    post('/api/v2/admin/user/item-grant', { auId, game, itemKind, itemId, amount }),
  grantCardItem: (cardId: number, game: string, itemKind: number, itemId: number, amount: number) =>
    post('/api/v2/admin/card/item-grant', { cardId, game, itemKind, itemId, amount }),
  setKeychipPlace: (keychipId: string, placeName: string): Promise<{ success: boolean, placeName: string }> =>
    post('/api/v2/admin/user/keychip-place', { keychipId, placeName }),
  setKeychip: (keychipId: string, enabled: boolean) =>
    post('/api/v2/admin/user/keychip-set', { keychipId, enabled }),
  addKeychip: (auId: number, keychipId: string) =>
    post('/api/v2/admin/user/keychip-add', { auId, keychipId }),
  deleteKeychip: (keychipId: string) =>
    post('/api/v2/admin/user/keychip-delete', { keychipId }),
  deleteUser: (auId: number) =>
    post('/api/v2/admin/user/delete', { auId }),
  deleteCard: (cardId: number) =>
    post('/api/v2/admin/card/delete', { cardId }),
}

export interface Tournament {
  id: number; name: string; enabled: boolean; active: boolean; expired: boolean;
  rankingKind: number; scoreType: number;
  noticeStartDate: string; noticeEndDate: string; startDate: string; endDate: string;
  entryStartDate: string; entryEndDate: string;
  musicIds: number[]; lockedMusicIds: number[];
}

export interface TournamentSong { musicId: number; level: number; achievement: number; deluxscore: number }

export interface TournamentRow {
  rank: number; name: string; username: string | null;
  totalScore: number; totalDxScore: number; playDate: string; songs: TournamentSong[];
}

export type TournamentInput = Omit<Tournament, "active" | "expired">

export interface Mai2Event { id: number; type: number; startDate: string; endDate: string; enabled: boolean }
export type Mai2EventStatus = "active" | "upcoming" | "ended" | "permanent" | "disabled"
/** A row of the event admin list: built-in and custom events together. */
export interface Mai2EventView extends Mai2Event { custom: boolean; status: Mai2EventStatus }
export const MAI2_EVENT = {
  list: (): Promise<Mai2Event[]> => post('/api/v2/game/mai2/event/admin/list'),
  overview: (): Promise<Mai2EventView[]> => post('/api/v2/game/mai2/event/admin/overview'),
  toggle: (id: number, enabled: boolean): Promise<{ success: boolean }> => post('/api/v2/game/mai2/event/admin/toggle', { id, enabled }),
  save: (event: Mai2Event): Promise<{ success: boolean }> => post('/api/v2/game/mai2/event/admin/save', {}, { json: event }),
  delete: (id: number): Promise<{ success: boolean }> => post('/api/v2/game/mai2/event/admin/delete', { id }),
}

/** Games that have website tournaments. Each game manages its own tournaments. */
export type TournamentGame = "mai2" | "chu3" | "ongeki"
export const TOURNAMENT_GAMES: { game: TournamentGame, label: string }[] = [
  { game: "mai2", label: "舞萌 DX" },
  { game: "chu3", label: "中二节奏" },
  { game: "ongeki", label: "音击" },
]

export const TOURNAMENT = {
  list: (game: TournamentGame = "mai2"): Promise<Tournament[]> =>
    post(`/api/v2/game/${game}/tournament/list`),
  ranking: (id: number, game: TournamentGame = "mai2"): Promise<{ tournament: Tournament, ranking: TournamentRow[] }> =>
    post(`/api/v2/game/${game}/tournament/ranking`, { id }),
  adminList: (game: TournamentGame = "mai2"): Promise<Tournament[]> =>
    post(`/api/v2/game/${game}/tournament/admin/list`),
  adminSave: (t: TournamentInput, game: TournamentGame = "mai2"): Promise<Tournament> =>
    post(`/api/v2/game/${game}/tournament/admin/save`, {}, { json: t }),
  adminDelete: (id: number, game: TournamentGame = "mai2") =>
    post(`/api/v2/game/${game}/tournament/admin/delete`, { id }),
}

export type AnnouncementLevel = "info" | "warning" | "danger"
export interface Announcement {
  id: number; title: string; content: string; level: AnnouncementLevel; enabled: boolean;
  startDate: string; endDate: string; active: boolean; updatedAt: string;
}
export type AnnouncementInput = Pick<Announcement, "id" | "title" | "content" | "level" | "enabled" | "startDate" | "endDate">
export const ANNOUNCEMENTS = {
  list: (): Promise<Announcement[]> => post('/api/v2/announcement/list'),
  adminList: (): Promise<Announcement[]> => post('/api/v2/admin/announcement/list'),
  adminSave: (a: AnnouncementInput): Promise<Announcement> => post('/api/v2/admin/announcement/save', {}, { json: a }),
  adminDelete: (id: number) => post('/api/v2/admin/announcement/delete', { id }),
}

export interface FeatureSwitch { key: string; label: string; enabled: boolean }
export interface NameRequestMine { game: string; newName: string; status: "PENDING" | "APPROVED" | "REJECTED"; rejectReason: string; submittedAt: number }
export interface NameNotice { id: number; game: string; newName: string; approved: boolean; rejectReason: string; submittedAt: number }
export interface NameRequestAdmin {
  id: number; auId: number; username: string | null; game: string; oldName: string; newName: string
  status: "PENDING" | "APPROVED" | "REJECTED"; submittedAt: number; reviewedAt: number | null
  reviewer: string | null; autoApproved: boolean; rejectReason: string
}
export const NAME_REVIEW = {
  status: (): Promise<{ enabled: boolean, requests: NameRequestMine[] }> => post('/api/v2/name-review/status'),
  notices: (): Promise<NameNotice[]> => post('/api/v2/name-review/notices'),
  ack: (ids: number[]) => post('/api/v2/name-review/ack', { ids: ids.join(",") }),
  adminList: (all = false): Promise<{ enabled: boolean, requests: NameRequestAdmin[] }> => post('/api/v2/admin/name-review/list', { all }),
  adminApprove: (id: number): Promise<NameRequestAdmin> => post('/api/v2/admin/name-review/approve', { id }),
  adminReject: (id: number, reason: string): Promise<NameRequestAdmin> => post('/api/v2/admin/name-review/reject', { id, reason }),
}

/** An item an admin gives away; only tickets have an amount above 1. */
export interface GrantItem { kind: number; id: number; amount: number; name: string | null; alreadyOwned?: boolean }
export interface Collectable { kind: number; id: number; name: string; genre: string; version: string; condition: string }
export interface RedeemCode {
  id: number; code: string; note: string; maxUses: number; usedCount: number; expiresAt: number | null
  enabled: boolean; createdAt: number; createdBy: string | null; items: GrantItem[]
}
export interface RedeemHistoryEntry { id: number; code: string | null; createdAt: number; items: GrantItem[] }
export interface RedeemLogEntry extends RedeemHistoryEntry { auId: number; username: string | null; admin: string | null; note: string }
export interface GrantOutcome { username: string; success: boolean; message?: string; items?: GrantItem[] }
interface Paged<T> { rows: T[]; total: number; pages: number }
const grantItems = (items: GrantItem[]) => items.map(({ kind, id, amount }) => ({ kind, id, amount }))
export const REDEEM = {
  use: (code: string): Promise<{ items: GrantItem[] }> => post('/api/v2/user/redeem/use', { code }),
  history: (): Promise<RedeemHistoryEntry[]> => post('/api/v2/user/redeem/history'),
  collectables: (kind: number, query: string): Promise<{ total: number, items: Collectable[] }> =>
    post('/api/v2/admin/redeem/collectables', { kind, query }),
  create: (request: { items: GrantItem[], count: number, maxUses: number, expiresAt: number | null, note: string }): Promise<RedeemCode[]> =>
    post('/api/v2/admin/redeem/create', {}, { json: { ...request, items: grantItems(request.items) } }),
  grant: (request: { items: GrantItem[], usernames: string[], note: string }): Promise<GrantOutcome[]> =>
    post('/api/v2/admin/redeem/grant', {}, { json: { ...request, items: grantItems(request.items) } }),
  list: (query: string, page: number): Promise<Paged<RedeemCode>> => post('/api/v2/admin/redeem/list', { query, page }),
  setEnabled: (ids: number[], enabled: boolean) => post('/api/v2/admin/redeem/set-enabled', { ids: ids.join(","), enabled }),
  remove: (ids: number[]) => post('/api/v2/admin/redeem/delete', { ids: ids.join(",") }),
  logs: (codeId: number | null, username: string, page: number): Promise<Paged<RedeemLogEntry>> =>
    post('/api/v2/admin/redeem/logs', { ...(codeId ? { codeId } : {}), username, page }),
}

export const FEATURES = {
  list: (): Promise<Record<string, boolean>> => post('/api/v2/switches/list'),
  adminList: (): Promise<FeatureSwitch[]> => post('/api/v2/admin/switches/list'),
  adminSet: (key: string, enabled: boolean): Promise<FeatureSwitch[]> => post('/api/v2/admin/switches/set', { key, enabled }),
}

export type FestaStatus = "upcoming" | "open" | "result" | "ended"
export interface FestaSide { sideId: number; point: number; percent: number; rank: number; circleCount: number }
export interface FestaInput {
  id: number; name: string; openEventId: number; resultEventId: number; sideIds: number[]
  startDate: string; endDate: string; resultEndDate: string; rallyPeriod: boolean; circleJoinNotAllowed: boolean
}
export interface Festa extends FestaInput { status: FestaStatus; circleCount: number; playerCount: number; sides: FestaSide[] }
export interface FestaCircle { circleId: number; circleName: string; sideId: number; point: number; rank: number; recordDate: string }
export const FESTA_ADMIN = {
  list: (): Promise<Festa[]> => post('/api/v2/admin/mai2-festa/list'),
  save: (festa: FestaInput): Promise<Festa> => post('/api/v2/admin/mai2-festa/save', {}, { json: festa }),
  remove: (id: number) => post('/api/v2/admin/mai2-festa/delete', { id }),
  circles: (id: number): Promise<FestaCircle[]> => post('/api/v2/admin/mai2-festa/circles', { id }),
  setCircleSide: (id: number, circleId: number, sideId: number) => post('/api/v2/admin/mai2-festa/circle-side', { id, circleId, sideId }),
}

export interface BindGameData { name: string; rating: number; lastLogin: string }
export interface BindPreview {
  user: { auId: number; username: string; displayName: string; cardCount: number }
  card: { id: number; luid: string; extId: number; isGhost: boolean; owner: string | null; ownerAuId: number | null } | null
  newCardId: string | null
  games: { game: string; label: string; onCard: BindGameData | null; onAccount: BindGameData | null }[]
}
export interface BindResult { success: boolean; created: boolean; migrated: string[]; previousOwner?: string | null }
export const CARD_BIND = {
  preview: (cardId: string, username: string): Promise<BindPreview> =>
    post('/api/v2/admin/card-bind/preview', { cardId, username }),
  bind: (cardId: string, username: string, migrate: string[], force: boolean): Promise<BindResult> =>
    post('/api/v2/admin/card-bind/bind', { cardId, username, migrate: migrate.join(','), force }),
}

export interface GhostPoolStatus {
  enabled: boolean; days: number; perPlayer: number;
  total: number; recorded: number; fromPlays: number; players: number; running: boolean;
  last: { finishedAt: string; players: number; written: number; removed: number } | null;
}
export const GHOST_ADMIN = {
  status: (): Promise<GhostPoolStatus> => post('/api/v2/admin/mai2-ghost/status'),
  seed: (): Promise<GhostPoolStatus> => post('/api/v2/admin/mai2-ghost/seed'),
}

export interface CircleAdminRow {
  circleId: number; circleName: string; circleCode: string; comment: string;
  ownerExtId: number; ownerName: string; isPublic: boolean; isAllowAnyoneJoin: boolean;
  memberCount: number; requestCount: number; createdAt: string;
}
export interface CircleAdminMember {
  extId: number; userName: string; playerRating: number; point: number;
  joinedAt: string; lastLoginDate: string; isOwner: boolean;
}
export const CIRCLE_ADMIN = {
  list: (query = "", page = 0): Promise<{ content: CircleAdminRow[], totalElements: number, totalPages: number, page: number }> =>
    post('/api/v2/admin/mai2-circle/list', { query, page }),
  members: (circleId: number): Promise<CircleAdminMember[]> =>
    post('/api/v2/admin/mai2-circle/members', { circleId }),
  update: (circleId: number, name: string, comment: string, allowAnyoneJoin: boolean): Promise<CircleAdminRow> =>
    post('/api/v2/admin/mai2-circle/update', { circleId, name, comment, allowAnyoneJoin }),
  kick: (circleId: number, extId: number) =>
    post('/api/v2/admin/mai2-circle/kick', { circleId, extId }),
  setOwner: (circleId: number, extId: number): Promise<CircleAdminRow> =>
    post('/api/v2/admin/mai2-circle/owner', { circleId, extId }),
  remove: (circleId: number) =>
    post('/api/v2/admin/mai2-circle/delete', { circleId }),
}

export const USERBOX = {
  getProfile: (): Promise<{ user: UserBox, items: UserItem[] }> =>
    post('/api/v2/game/chu3/user-box', {}),
  setUserBox: (d: { field: string, value: number | string }) =>
    post(`/api/v2/game/chu3/user-detail-set`, d),
  getUserProfile: (username: string): Promise<UserBox> =>
    post(`/api/v2/game/chu3/user-detail`, {username})
}

export const CARD = {
  summary: (cardId: string): Promise<{card: Card, summary: CardSummary}> =>
    post('/api/v2/card/summary', { cardId }),
  link: (props: { cardId: string, migrate: string }) =>
    post('/api/v2/card/link', props),
  unlink: (cardId: string) =>
    post('/api/v2/card/unlink', { cardId }),
  userGames: (username: string): Promise<CardSummary> =>
    post('/api/v2/card/user-games', { username }),
}

export const GAME = {
  trend: (username: string, game: GameName): Promise<TrendEntry[]> =>
    post(`/api/v2/game/${game}/trend`, { username }),
  photos: (): Promise<string[]> =>
    post(`/api/v2/game/mai2/my-photo`, { }),
  userSummary: (username: string, game: GameName): Promise<GenericGameSummary> =>
    post(`/api/v2/game/${game}/user-summary`, { username }),
  playlog: (game: GameName, id: number): Promise<GenericGamePlaylog> =>
    post(`/api/v2/game/${game}/playlog`, { id }),
  ranking: (game: GameName, page?: number): Promise<GenericRanking[]> =>
    post(`/api/v2/game/${game}/ranking`, typeof page === "number" ? { page } : {}),
  changeName: (game: GameName, newName: string): Promise<{ newName: string }> =>
    post(`/api/v2/game/${game}/change-name`, { newName }),
  export: (game: GameName): Promise<Record<string, any>> =>
    post(`/api/v2/game/${game}/export`),
  import: (game: GameName, data: any): Promise<Record<string, any>> =>
    post(`/api/v2/game/${game}/import`, {}, { json: data }),
  importMusicDetail: (game: GameName, data: any): Promise<Record<string, any>> =>
    post(`/api/v2/game/${game}/import-music-detail`, {}, { json: data }),
  setRival: (game: GameName, rivalUserName: string, isAdd: boolean) =>
    post(`/api/v2/game/${game}/set-rival`, { rivalUserName, isAdd }),
}

export const CIRCLE = {
  info: (aimeId: string) => post('/api/game/maimai2/userCircleInfo', { aimeId }),
  list: (aimeId: string, page = 0) => post('/api/game/maimai2/circle', { aimeId, page }),
  members: (aimeId: string, page = 0) => post('/api/game/maimai2/circleMemberUser', { aimeId, page }),
  requests: (aimeId: string, page = 0) => post('/api/game/maimai2/requestJoinCircleList', { aimeId, page }),
  create: (aimeId: string, circle: Record<string, unknown>) => post('/api/game/maimai2/createCircle', { aimeId }, { json: circle }),
  update: (aimeId: string, circle: Record<string, unknown>) => post('/api/game/maimai2/updateCircle', { aimeId }, { json: circle }),
  join: (aimeId: string, circleId: number) => post('/api/game/maimai2/requestJoinCircle', { aimeId, circleId }),
  joinByCode: (aimeId: string, circleCode: string) => post('/api/game/maimai2/requestJoinCircleByCode', { aimeId, circleCode }),
  leave: (aimeId: string) => post('/api/game/maimai2/exitCircle', { aimeId }),
  dissolve: (aimeId: string) => post('/api/game/maimai2/dissolveCircle', { aimeId }),
  kick: (aimeId: string, userCode: string) => post('/api/game/maimai2/deleteUserToCircle', { aimeId, userCode }),
  approve: (aimeId: string, userCode: string) => post('/api/game/maimai2/approveUserJoinCircle', { aimeId, userCode }),
  reject: (aimeId: string, userCode: string) => post('/api/game/maimai2/rejectUserJoinCircle', { aimeId, userCode }),
}

export const SOCIAL = {
  state: (aimeId: string) => post('/api/game/maimai2/social', { aimeId }),
  search: (aimeId: string, username: string) => post('/api/game/maimai2/socialSearch', { aimeId, username }),
  request: (aimeId: string, username: string) => post('/api/game/maimai2/socialRequest', { aimeId, username }),
  accept: (aimeId: string, friendId: number) => post('/api/game/maimai2/socialAccept', { aimeId, friendId }),
  reject: (aimeId: string, friendId: number) => post('/api/game/maimai2/socialReject', { aimeId, friendId }),
  remove: (aimeId: string, friendId: number) => post('/api/game/maimai2/socialRemove', { aimeId, friendId }),
  rival: (aimeId: string, rivalId: number, isAdd: boolean) => post('/api/game/maimai2/socialRival', { aimeId, rivalId, isAdd }),
}

export const DATA = {
  allMusic: (game: GameName): Promise<AllMusic> =>
    fetchJson<AllMusic>(`${DATA_HOST}/d/${game}/00/all-music.json`),
  allItems: (game: GameName): Promise<Record<string, Record<string, any>>> =>
    fetchJson<Record<string, Record<string, any>>>(`${DATA_HOST}/d/${game}/00/all-items.json`),
}

export const SETTING = {
  get: (): Promise<GameOption[]> =>
    post('/api/v2/settings/get', {}),
  set: (key: string, value: any) =>
    post('/api/v2/settings/set', { key, value: `${value}` }),
  detailSet: (game: string, field: string, value: any) =>
    post(`/api/v2/game/${game}/user-detail-set`, { field, value }),
  optionGet: (game: string): Promise<GameUserOption> =>
    post(`/api/v2/game/${game}/user-option`),
  optionSet: (game: string, field: string, value: number): Promise<void> =>
    post(`/api/v2/game/${game}/user-option-set`, { field, value }),
}

export const TRANSFER = {
  check: (d: AllNetClient): Promise<TrCheckGood> =>
    post('/api/v2/transfer/check', {}, { json: d }),
  pull: (d: AllNetClient, callback: (data: TrStreamMessage) => void) =>
    postStream('/api/v2/transfer/pull', {}, callback, { json: d }),
  push: (d: AllNetClient, data: string) =>
    post('/api/v2/transfer/push', {}, { json: { client: d, data } }),
}

export const FEDY = {
  status: (): Promise<{ linkedAt: number }> =>
    post('/api/v2/fedy/status'),
  link: (nonce: string): Promise<{ linkedAt: number }> =>
    post('/api/v2/fedy/link', { nonce }),
  unlink: () =>
    post('/api/v2/fedy/unlink'),
}

// @ts-ignore
window.sdk = { USER, USERBOX, CARD, GAME, DATA, SETTING, TRANSFER, FEDY }

// Annual report (maimai DX)
export interface AnnualStatus { open: boolean; year: number; startDate: string; endDate: string }
export interface AnnualPlay { date: string; time: string; musicId: number; level: number; achievement: number }
export interface AnnualChart { musicId: number; level: number; plays: number; best: number; combo: number; sync: number; first: string }
export interface AnnualMonth { year: number; month: number; plays: number; topMusicId: number | null; topLevel: number; topPlays: number; topBest: number }
export interface AnnualNamed { name: string; plays: number }
export interface AnnualStats {
  plays: number; credits: number; days: number; songs: number; longestStreak: number; notes: number; newRecords: number
  ratingStart: number; ratingEnd: number
  grades: Record<"sssPlus" | "sss" | "apPlus" | "ap" | "fcPlus" | "fc", number>
  months: AnnualMonth[]; hours: number[]
  firstPlay: AnnualPlay | null; busiestDay: { date: string, plays: number } | null
  earliest: AnnualPlay | null; latest: AnnualPlay | null
  charts: AnnualChart[]; shops: AnnualNamed[]; partners: AnnualNamed[]
}
export interface AnnualReport {
  year: number; dataStart: string; dataEnd: string
  player: { name: string, rating: number, highestRating: number }
  stats: AnnualStats
  best35: string[]; best15: string[]
  message: string; shareCode?: string | null
}
export interface AnnualConfig { enabled: boolean; year: number; startDate: string; endDate: string; dataStart: string; dataEnd: string }
export interface AnnualViews {
  year: number; viewers: number; views: number; newToday: number; shared: number; shareViews: number
  daily: { date: string, viewers: number }[]
  recent: { auId: number, username: string, viewCount: number, shareViewCount: number, firstViewedAt: string | null, lastViewedAt: string | null }[]
}

export const ANNUAL = {
  status: (): Promise<AnnualStatus> => post('/api/v2/game/mai2/annual/status'),
  report: (): Promise<AnnualReport> => post('/api/v2/game/mai2/annual/report'),
  shared: (code: string): Promise<AnnualReport> => post('/api/v2/game/mai2/annual/shared', { code }),
  message: (message: string): Promise<{ message: string }> => post('/api/v2/game/mai2/annual/message', { message }),
  share: (): Promise<{ shareCode: string }> => post('/api/v2/game/mai2/annual/share'),
  unshare: () => post('/api/v2/game/mai2/annual/unshare'),
  adminConfig: (): Promise<AnnualConfig> => post('/api/v2/admin/mai2-annual/config'),
  adminSave: (c: AnnualConfig): Promise<AnnualConfig> => post('/api/v2/admin/mai2-annual/save', { ...c }),
  adminViews: (year: number): Promise<AnnualViews> => post('/api/v2/admin/mai2-annual/views', { year }),
}
