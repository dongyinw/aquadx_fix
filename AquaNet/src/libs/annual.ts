// Annual report: entry visibility, the figures derived on the page, and the long share picture.
import { writable } from "svelte/store"
import { DATA_HOST } from "./config"
import { ANNUAL } from "./sdk"
import type { AnnualReport, AnnualStatus } from "./sdk"
import type { AllMusic, MusicMeta } from "./generalTypes"
import { fmtAchievement, getMult } from "./scoring"
import qrcode from "./vendor/qrcode.js"

/** Drives the entry points; they stay hidden until the server says the activity is open. */
export const ANNUAL_STATUS = writable<AnnualStatus>({ open: false, year: new Date().getFullYear(), startDate: "", endDate: "" })
export const refreshAnnualStatus = () => ANNUAL.status().then(s => ANNUAL_STATUS.set(s)).catch(() => {})
void refreshAnnualStatus()

export const LEVEL_NAMES: Record<number, string> = { 0: "BASIC", 1: "ADVANCED", 2: "EXPERT", 3: "MASTER", 4: "Re:MASTER", 10: "宴" }
export const LEVEL_COLORS: Record<number, string> = { 0: "#45c124", 1: "#f5a623", 2: "#ff5a66", 3: "#a352d9", 4: "#c49bf0", 10: "#ff4fd0" }

const VERSIONS: Record<string, string> = {
  "1.00": "maimai ～ DX", "1.05": "DX PLUS", "1.10": "Splash", "1.15": "Splash PLUS", "1.20": "UNiVERSE",
  "1.25": "UNiVERSE PLUS", "1.30": "FESTiVAL", "1.35": "FESTiVAL PLUS", "1.40": "BUDDiES", "1.45": "BUDDiES PLUS",
  "1.50": "PRiSM", "1.55": "PRiSM PLUS", "1.60": "CiRCLE", "1.65": "CiRCLE PLUS",
}

export const coverOf = (musicId: number) => `${DATA_HOST}/d/mai2/music/00${musicId.toString().padStart(6, "0").substring(2)}.png`

export interface SongView {
  musicId: number; level: number; title: string; cover: string; levelName: string; lv: string; color: string
}

export function songOf(music: AllMusic, musicId: number, level: number): SongView {
  const meta: MusicMeta | undefined = music[musicId]
  const lv = meta?.notes?.[level === 10 ? 0 : level]?.lv
  return {
    musicId, level, title: meta?.name ?? `#${musicId}`, cover: coverOf(musicId),
    levelName: LEVEL_NAMES[level] ?? String(level), lv: lv ? lv.toFixed(1) : "", color: LEVEL_COLORS[level] ?? "#888",
  }
}

/** Rating one chart is worth, from its constant and the achievement in 1/10000 percent. */
export function chartRating(music: AllMusic, musicId: number, level: number, achievement: number) {
  const lv = music[musicId]?.notes?.[level]?.lv
  if (!lv) return 0
  return Math.floor(lv * Number(getMult(achievement, "mai2")[1]) * Math.min(100.5, achievement / 10000) / 100)
}

export interface Rated extends SongView { achievement: number; ra: number }

/** Entries of the stored rating composition: musicId:level:romVersion:achievement. */
export function ratedList(music: AllMusic, items: string[]): Rated[] {
  return items.map(item => item.split(":").map(Number))
    .filter(([musicId, , , achievement]) => musicId > 0 && achievement > 0)
    .map(([musicId, level, , achievement]) => ({
      ...songOf(music, musicId, level), achievement, ra: chartRating(music, musicId, level, achievement),
    }))
    .sort((a, b) => b.ra - a.ra)
}

export interface NearMiss extends Rated { target: number; gap: number; gain: number }

/** Rating songs that are at most half a percent below the next rank. */
export function nearMisses(music: AllMusic, rated: Rated[]): NearMiss[] {
  const thresholds = [970000, 980000, 990000, 995000, 1000000, 1005000]
  return rated.flatMap(song => {
    const target = thresholds.find(t => t > song.achievement)
    if (!target || target - song.achievement > 5000) return []
    const gain = chartRating(music, song.musicId, song.level, target) - song.ra
    return gain > 0 ? [{ ...song, target, gap: target - song.achievement, gain }] : []
  }).sort((a, b) => a.gap - b.gap).slice(0, 5)
}

export interface Share { name: string; plays: number; charts: number; percent: number }

function shares(entries: [string, number][]): Share[] {
  const map = new Map<string, Share>()
  let total = 0
  for (const [name, plays] of entries) {
    const row = map.get(name) ?? { name, plays: 0, charts: 0, percent: 0 }
    row.plays += plays
    row.charts++
    total += plays
    map.set(name, row)
  }
  return [...map.values()].sort((a, b) => b.plays - a.plays).map(r => ({ ...r, percent: total ? r.plays / total * 100 : 0 }))
}

export function analyse(report: AnnualReport, music: AllMusic) {
  const charts = report.stats.charts
  const known = charts.filter(c => music[c.musicId])
  const versionName = (ver: unknown) => {
    const key = /(\d\.\d\d)/.exec(String(ver))?.[1]
    return key ? VERSIONS[key] ?? `Ver ${key}` : "其他"
  }
  const meta = (id: number) => music[id] as MusicMeta & { genre?: string }
  const best35 = ratedList(music, report.best35)
  const best15 = ratedList(music, report.best15)
  const average = (list: Rated[]) => list.length ? list.reduce((sum, s) => sum + s.ra, 0) / list.length : 0
  const topRated = known.filter(c => c.level !== 10)
    .map(c => ({ ...songOf(music, c.musicId, c.level), achievement: c.best, ra: chartRating(music, c.musicId, c.level, c.best) }))
    .sort((a, b) => b.ra - a.ra || b.achievement - a.achievement)[0]
  const favourite = charts[0]
  return {
    versions: shares(known.map(c => [versionName(meta(c.musicId).ver), c.plays])),
    genres: shares(known.filter(c => meta(c.musicId).genre).map(c => [meta(c.musicId).genre!, c.plays])),
    composers: shares(known.filter(c => meta(c.musicId).composer).map(c => [meta(c.musicId).composer, c.plays])).slice(0, 5),
    levels: shares(charts.map(c => [LEVEL_NAMES[c.level] ?? String(c.level), c.plays])),
    favourite: favourite ? { ...songOf(music, favourite.musicId, favourite.level), ...favourite } : null,
    topRated,
    best35, best15, average35: average(best35), average15: average(best15),
    near: nearMisses(music, [...best35, ...best15]),
  }
}
export type Analysis = ReturnType<typeof analyse>

export interface Persona { title: string; tags: string[]; review: string[] }

/** A light-hearted verdict made from the numbers. */
export function persona(report: AnnualReport, data: Analysis): Persona {
  const s = report.stats
  const night = s.hours.reduce((sum, n, hour) => sum + (hour >= 21 || hour < 7 ? n : 0), 0)
  const morning = s.hours.reduce((sum, n, hour) => sum + (hour >= 7 && hour < 12 ? n : 0), 0)
  const rate = (n: number) => s.plays ? n / s.plays : 0
  const repeat = s.charts.length ? s.plays / s.charts.length : 0
  const candidates: [boolean, string][] = [
    [s.plays === 0, "等待开机的新朋友"],
    [s.grades.apPlus + s.grades.ap >= 20, "理论值追猎者"],
    [s.plays >= 2000, "框体守护神"],
    [rate(night) >= 0.4, "夜场之王"],
    [repeat >= 3, "单曲循环艺术家"],
    [s.longestStreak >= 7, "全勤打卡人"],
    [s.songs >= 300, "曲库探险家"],
    [rate(morning) >= 0.4, "晨练舞者"],
    [true, "快乐音游人"],
  ]
  const tags = [`${s.days} 天出勤`, `${s.songs} 首曲目`]
  if (data.genres[0]) tags.push(data.genres[0].name)
  if (data.levels[0]) tags.push(`${data.levels[0].name} 常客`)

  const review: string[] = []
  if (s.plays) {
    review.push(s.days >= 100 ? `一年有 ${s.days} 天在机台前，舞萌已经是你的日常通勤。`
      : s.days >= 30 ? `出勤 ${s.days} 天，节奏稳定，手套应该换过几副了。`
      : `今年只见了 ${s.days} 面，但每一面都算数。`)
    const delta = s.ratingEnd - s.ratingStart
    review.push(delta > 500 ? `Rating 一年涨了 ${delta}，这不是进步，是进化。`
      : delta > 0 ? `Rating 稳稳涨了 ${delta}，推分这件事你没有放弃。`
      : "Rating 没怎么动？没关系，有些局就是纯图个开心。")
    if (data.favourite && data.favourite.plays >= 10) review.push(`《${data.favourite.title}》打了 ${data.favourite.plays} 次，谱面看到你都要打招呼了。`)
    if (data.near.length) review.push(`《${data.near[0].title}》只差 ${fmtAchievement(data.near[0].gap)}%，明年第一局就它了。`)
  } else review.push("这一年还没有游玩记录，明年的故事从第一次刷卡开始。")

  return { title: candidates.find(([ok]) => ok)![1], tags, review }
}

export function qrDataUrl(text: string, size = 220) {
  const qr = qrcode(0, "M")
  qr.addData(text)
  qr.make()
  const count = qr.getModuleCount()
  const cell = Math.floor(size / (count + 4))
  const canvas = document.createElement("canvas")
  canvas.width = canvas.height = cell * (count + 4)
  const ctx = canvas.getContext("2d")!
  ctx.fillStyle = "#fff"
  ctx.fillRect(0, 0, canvas.width, canvas.height)
  ctx.fillStyle = "#000"
  for (let row = 0; row < count; row++)
    for (let col = 0; col < count; col++)
      if (qr.isDark(row, col)) ctx.fillRect((col + 2) * cell, (row + 2) * cell, cell, cell)
  return canvas
}

/** A cover that cannot be fetched (or not with CORS) is left out instead of breaking the picture. */
function loadImage(src: string): Promise<HTMLImageElement | null> {
  return new Promise(resolve => {
    const img = new Image()
    const done = (value: HTMLImageElement | null) => { clearTimeout(timer); resolve(value) }
    const timer = setTimeout(() => done(null), 8000)
    img.crossOrigin = "anonymous"
    img.onload = () => done(img)
    img.onerror = () => done(null)
    img.src = src
  })
}

export async function drawPoster(report: AnnualReport, data: Analysis, who: Persona, link: string): Promise<string> {
  const s = report.stats
  const wall = [...data.best35, ...data.best15].sort((a, b) => b.ra - a.ra).slice(0, 8)
  const covers = await Promise.all([data.favourite, ...wall].map(song => song ? loadImage(song.cover) : null))
  const height = 2460
  const canvas = document.createElement("canvas")
  canvas.width = 1080
  canvas.height = height
  const ctx = canvas.getContext("2d")!

  const background = ctx.createLinearGradient(0, 0, 1080, height)
  background.addColorStop(0, "#0a1630")
  background.addColorStop(0.5, "#10213f")
  background.addColorStop(1, "#241438")
  ctx.fillStyle = background
  ctx.fillRect(0, 0, 1080, height)

  function text(value: string, x: number, y: number, size: number, color = "#eef6ff", width = 960, align: CanvasTextAlign = "left", weight = 700) {
    ctx.font = `${weight} ${size}px "PingFang SC","Microsoft YaHei",sans-serif`
    ctx.fillStyle = color
    ctx.textAlign = align
    ctx.textBaseline = "middle"
    let line = value
    while (line && ctx.measureText(line).width > width) line = line.slice(0, -2) + "…"
    ctx.fillText(line, x, y)
  }
  /** Wrapped text; returns the y below the last line. */
  function paragraph(value: string, x: number, y: number, size: number, color: string, width: number, maxLines = 3) {
    ctx.font = `500 ${size}px "PingFang SC","Microsoft YaHei",sans-serif`
    const lines = [""]
    for (const char of value) {
      if (ctx.measureText(lines[lines.length - 1] + char).width > width) lines.push("")
      lines[lines.length - 1] += char
    }
    lines.slice(0, maxLines).forEach((line, i) => text(line, x, y + i * size * 1.5, size, color, width + size, "left", 500))
    return y + Math.min(lines.length, maxLines) * size * 1.5
  }
  function box(x: number, y: number, w: number, h: number, fill = "rgba(255,255,255,0.07)") {
    ctx.beginPath()
    ctx.roundRect(x, y, w, h, 24)
    ctx.fillStyle = fill
    ctx.fill()
  }
  function image(img: HTMLImageElement | null, x: number, y: number, size: number) {
    ctx.save()
    ctx.beginPath()
    ctx.roundRect(x, y, size, size, 16)
    ctx.clip()
    ctx.fillStyle = "#1d2f52"
    ctx.fillRect(x, y, size, size)
    if (img) ctx.drawImage(img, x, y, size, size)
    ctx.restore()
  }

  text(`MikuNet  ·  ${report.year} ANNUAL REPORT`, 60, 76, 28, "#35f0de")
  text("舞萌 DX 年度报告", 60, 150, 72)
  text(report.player.name, 60, 250, 52, "#ff9ccf", 640)
  text("DX RATING", 1020, 215, 24, "#a2b7cf", 300, "right")
  text(String(report.player.rating), 1020, 275, 84, "#ffd166", 340, "right")

  const metrics: [string, string][] = [
    ["游玩曲目", `${s.plays} 次`], ["出勤天数", `${s.days} 天`], ["开局次数", `${s.credits} 局`],
    ["不同曲目", `${s.songs} 首`], ["敲击音符", s.notes.toLocaleString()], ["最长连续出勤", `${s.longestStreak} 天`],
  ]
  metrics.forEach(([label, value], i) => {
    const x = 60 + (i % 3) * 325, y = 340 + Math.floor(i / 3) * 160
    box(x, y, 310, 144)
    text(label, x + 24, y + 40, 24, "#a2b7cf")
    text(value, x + 24, y + 96, 44, "#35f0de", 270)
  })

  box(60, 676, 960, 330)
  text("每月游玩次数", 96, 724, 30)
  const max = Math.max(1, ...s.months.map(m => m.plays))
  // 12 months, or 13 when the data period starts in the middle of one.
  const step = 888 / s.months.length
  s.months.forEach((m, i) => {
    const x = 110 + i * step, h = m.plays / max * 170
    box(x, 946 - h, 46, Math.max(h, 4), m.plays === max ? "#ff6fb0" : "#35b8d0")
    text(String(m.plays), x + 23, 924 - h, 20, "#eef6ff", 70, "center")
    text(`${m.month}月`, x + 23, 976, 20, "#a2b7cf", 70, "center")
  })

  box(60, 1030, 960, 130)
  const grades: [string, number][] = [["SSS+", s.grades.sssPlus], ["SSS", s.grades.sss], ["AP+", s.grades.apPlus], ["AP", s.grades.ap], ["FC+", s.grades.fcPlus], ["FC", s.grades.fc]]
  grades.forEach(([label, value], i) => {
    text(label, 140 + i * 160, 1066, 24, "#ffd166", 140, "center")
    text(String(value), 140 + i * 160, 1118, 42, "#eef6ff", 140, "center")
  })

  let y = 1190
  if (data.favourite) {
    box(60, y, 960, 260)
    image(covers[0], 90, y + 30, 200)
    text("年度唱片", 320, y + 56, 26, "#35f0de")
    text(data.favourite.title, 320, y + 116, 42, "#eef6ff", 660)
    text(`${data.favourite.levelName} ${data.favourite.lv}`, 320, y + 172, 28, data.favourite.color)
    text(`游玩 ${data.favourite.plays} 次 · 最佳 ${fmtAchievement(data.favourite.best)}%`, 320, y + 218, 28, "#a2b7cf", 660)
  }
  y = 1490
  text("B50 曲绘墙", 60, y, 32)
  wall.forEach((song, i) => {
    const x = 60 + (i % 4) * 245, top = y + 40 + Math.floor(i / 4) * 280
    image(covers[i + 1], x, top, 225)
    text(song.title, x, top + 242, 20, "#eef6ff", 225)
    text(`${fmtAchievement(song.achievement)}% · ${song.ra}`, x, top + 266, 18, "#a2b7cf", 225)
  })

  box(60, 2100, 690, 300)
  text("年度人格", 92, 2142, 24, "#ff9ccf")
  text(who.title, 92, 2194, 46, "#eef6ff", 630)
  paragraph(report.message || who.review[0], 92, 2256, 26, "#a2b7cf", 620, 3)
  box(770, 2100, 250, 300, "#ffffff")
  ctx.imageSmoothingEnabled = false
  ctx.drawImage(qrDataUrl(link), 785, 2115, 220, 220)
  text("扫码查看年报", 895, 2366, 24, "#10202b", 230, "center")
  text("MikuNet", 540, 2432, 24, "#6e85a1", 400, "center")

  return canvas.toDataURL("image/png")
}
