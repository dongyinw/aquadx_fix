<!-- maimai DX annual report: a page-by-page look back at the year, with a long picture and a share link. -->
<script lang="ts">
  import { onDestroy, onMount, tick } from "svelte"
  import Icon from "../components/ui/Icon.svelte"
  import Spinner from "../components/ui/Spinner.svelte"
  import EmptyState from "../components/ui/EmptyState.svelte"
  import { ANNUAL, DATA, USER } from "../libs/sdk"
  import type { AnnualPlay, AnnualReport } from "../libs/sdk"
  import { analyse, drawPoster, persona, songOf, type Analysis, type Persona } from "../libs/annual"
  import type { AllMusic } from "../libs/generalTypes"
  import { fmtAchievement } from "../libs/scoring"
  import { coverNotFound } from "../libs/ui"
  import { errorMessage, toast } from "../libs/toast"
  import { confirmDialog } from "../libs/confirm"

  const shareParam = new URL(window.location.href).searchParams.get("share")

  let report: AnnualReport | null = null
  let music: AllMusic = {}
  let data: Analysis
  let who: Persona
  let error = ""
  let loading = true
  let page = 0
  let shareCode = ""
  let message = ""
  let savingMessage = false
  let drawing = false
  let poster = ""
  let deck: HTMLElement

  $: s = report?.stats
  $: titles = report ? [
    "封面", "年度足迹",
    ...(s!.plays ? ["时间记录", "年度唱片", "舞萌日历", "年度成就", "版本与曲风", "常玩难度"] : []),
    ...(data.best35.length ? ["B50 曲绘墙"] : []),
    ...(data.near.length ? ["只差一点点"] : []),
    ...(s!.shops.length || s!.partners.length ? ["足迹与牌友"] : []),
    "年度人格", "分享",
  ] : []
  $: current = titles[page]
  $: link = shareCode ? `${window.location.origin}/annual?share=${shareCode}` : ""
  $: peak = s ? s.months.reduce((a, b) => b.plays > a.plays ? b : a) : null
  $: maxMonth = Math.max(1, peak?.plays ?? 0)
  $: maxHour = s ? Math.max(1, ...s.hours) : 1

  async function load() {
    if (!shareParam && !USER.isLoggedIn()) {
      window.location.href = "/"
      return
    }
    try {
      const [r, m] = await Promise.all([shareParam ? ANNUAL.shared(shareParam) : ANNUAL.report(), DATA.allMusic("mai2")])
      music = m
      data = analyse(r, m)
      who = persona(r, data)
      shareCode = r.shareCode ?? ""
      message = r.message
      report = r
    } catch (e) {
      error = errorMessage(e)
    } finally {
      loading = false
    }
  }

  async function go(next: number) {
    if (next < 0 || next >= titles.length || next === page) return
    page = next
    await tick()
    deck?.scrollIntoView({ block: "start", behavior: "smooth" })
  }

  function onKey(e: KeyboardEvent) {
    if (!report || (e.target as HTMLElement).closest("input, textarea")) return
    if (e.key === "Escape") poster = ""
    else if (e.key === "ArrowRight") void go(page + 1)
    else if (e.key === "ArrowLeft") void go(page - 1)
  }

  let touch: { x: number, y: number } | null = null
  const touchStart = (e: TouchEvent) => touch = { x: e.touches[0].clientX, y: e.touches[0].clientY }
  function touchEnd(e: TouchEvent) {
    if (!touch) return
    const dx = e.changedTouches[0].clientX - touch.x, dy = e.changedTouches[0].clientY - touch.y
    touch = null
    if (Math.abs(dx) > 60 && Math.abs(dx) > Math.abs(dy) * 1.5) void go(page + (dx < 0 ? 1 : -1))
  }

  const playText = (p: AnnualPlay) => `《${songOf(music, p.musicId, p.level).title}》 ${fmtAchievement(p.achievement)}%`
  const date = (d: string) => `${Number(d.slice(5, 7))} 月 ${Number(d.slice(8, 10))} 日`

  async function saveMessage() {
    savingMessage = true
    try {
      message = (await ANNUAL.message(message)).message
      report!.message = message
      toast.success("已写入年报")
    } catch (e) { toast.error(errorMessage(e)) } finally { savingMessage = false }
  }

  async function ensureShare() {
    if (!shareCode) shareCode = (await ANNUAL.share()).shareCode
    return `${window.location.origin}/annual?share=${shareCode}`
  }

  async function copyLink() {
    try {
      const url = await ensureShare()
      try {
        await navigator.clipboard.writeText(url)
        toast.success("分享链接已复制")
      } catch { toast.success("分享链接已生成，请长按下方链接复制") }
    } catch (e) { toast.error(errorMessage(e)) }
  }

  async function stopSharing() {
    if (!await confirmDialog({ title: "关闭分享链接", message: "关闭后别人打开原链接和长图上的二维码都看不到你的年报。", confirmText: "关闭", danger: true })) return
    try {
      await ANNUAL.unshare()
      shareCode = ""
      toast.success("分享链接已关闭")
    } catch (e) { toast.error(errorMessage(e)) }
  }

  async function makePoster() {
    drawing = true
    try {
      // The picture carries a QR code, so it needs the public link.
      const url = shareParam ? window.location.href : await ensureShare()
      poster = await drawPoster(report!, data, who, url)
    } catch (e) {
      toast.error(`长图生成失败：${errorMessage(e)}`)
    } finally { drawing = false }
  }

  onMount(() => {
    window.addEventListener("keydown", onKey)
    void load()
  })
  onDestroy(() => window.removeEventListener("keydown", onKey))
</script>

<main class="page page-narrow annual">
  {#if loading}
    <div class="center"><Spinner /><p>正在翻阅你这一年的记录…</p></div>
  {:else if error || !report || !s}
    <EmptyState icon="solar:calendar-mark-bold-duotone" title={error || "无法读取年报"}>
      <a class="btn" href="/home">返回首页</a>
    </EmptyState>
  {:else}
    <section class="slide card" bind:this={deck} aria-label={current} on:touchstart|passive={touchStart} on:touchend={touchEnd}>
      {#key page}
        <div class="content">
          <span class="kicker">{String(page + 1).padStart(2, "0")} / {current}</span>

          {#if current === "封面"}
            <h1>{report.year}<br />舞萌 DX 年度报告</h1>
            <p class="name">{report.player.name}</p>
            <div class="rating"><small>DX RATING</small><strong>{report.player.rating}</strong></div>
            {#if s.ratingStart && s.ratingEnd}
              <p>期初 <b>{s.ratingStart}</b> → 期末 <b>{s.ratingEnd}</b>（{s.ratingEnd >= s.ratingStart ? "+" : ""}{s.ratingEnd - s.ratingStart}）</p>
            {/if}
            <p class="muted">数据统计：{report.dataStart.slice(0, 10)} 至 {report.dataEnd.slice(0, 10)}</p>
            <p class="muted">那些熟悉的旋律，你还记得几首？</p>

          {:else if current === "年度足迹"}
            <h2>这一年，你来过 {s.days} 天</h2>
            <div class="metrics">
              <div class="metric"><small>游玩曲目</small><b>{s.plays}</b></div>
              <div class="metric"><small>开局次数</small><b>{s.credits}</b></div>
              <div class="metric"><small>不同曲目</small><b>{s.songs}</b></div>
              <div class="metric"><small>最长连续出勤</small><b>{s.longestStreak} 天</b></div>
              <div class="metric"><small>敲击音符</small><b>{s.notes.toLocaleString()}</b></div>
              <div class="metric"><small>刷新纪录</small><b>{s.newRecords}</b></div>
            </div>
            <div class="bars">
              {#each s.months as m}
                <div class="bar" title={`${m.year} 年 ${m.month} 月 ${m.plays} 次`}>
                  <small>{m.plays || ""}</small><i class:peak={m.plays === maxMonth} style={`height:${m.plays / maxMonth * 100}px`}></i><span>{m.month}</span>
                </div>
              {/each}
            </div>
            {#if peak?.plays}<p><b>{peak.month} 月</b>是你最热烈的一个月，一共玩了 <b>{peak.plays}</b> 首。</p>{/if}

          {:else if current === "时间记录"}
            <h2>时间记得很清楚</h2>
            {#if s.firstPlay}<div class="row-card"><small>年度第一首 · {date(s.firstPlay.date)}</small><span>{playText(s.firstPlay)}</span></div>{/if}
            {#if s.busiestDay}<div class="row-card"><small>最投入的一天 · {date(s.busiestDay.date)}</small><span>一天打了 {s.busiestDay.plays} 首</span></div>{/if}
            {#if s.earliest}<div class="row-card"><small>最早开局 · {date(s.earliest.date)} {s.earliest.time}</small><span>{playText(s.earliest)}</span></div>{/if}
            {#if s.latest}<div class="row-card"><small>最晚收工 · {date(s.latest.date)} {s.latest.time}</small><span>{playText(s.latest)}</span></div>{/if}
            <div class="bars hours">
              {#each s.hours as n, hour}
                <div class="bar" title={`${hour} 时 ${n} 次`}><i class:peak={n === maxHour} style={`height:${n / maxHour * 70}px`}></i><span>{hour % 6 === 0 ? hour : ""}</span></div>
              {/each}
            </div>
            <p class="muted">一天中各时段的游玩分布</p>

          {:else if current === "年度唱片" && data.favourite}
            <h2>你的年度唱片</h2>
            <div class="disc"><img src={data.favourite.cover} alt="" on:error={coverNotFound} /></div>
            <h3>{data.favourite.title}</h3>
            <p><span class="chip" style={`--c:${data.favourite.color}`}>{data.favourite.levelName} {data.favourite.lv}</span></p>
            <p>今年你选了它 <b>{data.favourite.plays}</b> 次，最好成绩 <b>{fmtAchievement(data.favourite.best)}%</b>。<br />最舍不得切歌的，就是这一张。</p>
            <div class="songs">
              {#each s.charts.slice(1, 6).map(c => ({ ...songOf(music, c.musicId, c.level), plays: c.plays, best: c.best })) as song}
                <div class="song"><img src={song.cover} alt="" loading="lazy" on:error={coverNotFound} /><span><strong>{song.title}</strong><small style={`color:${song.color}`}>{song.levelName} {song.lv}</small></span><em>{song.plays} 次<br />{fmtAchievement(song.best)}%</em></div>
              {/each}
            </div>

          {:else if current === "舞萌日历"}
            <h2>舞萌日历</h2>
            <p class="muted">每个月，你反复选中了这些</p>
            <div class="months">
              {#each s.months as m}
                <div class="month">
                  <time>{m.month} 月</time>
                  {#if m.topMusicId}
                    {@const song = songOf(music, m.topMusicId, m.topLevel)}
                    <img src={song.cover} alt="" loading="lazy" on:error={coverNotFound} />
                    <strong title={song.title}>{song.title}</strong><small>{m.topPlays} 次 · {fmtAchievement(m.topBest)}%</small>
                  {:else}
                    <span class="blank">♪</span><small>暂无记录</small>
                  {/if}
                </div>
              {/each}
            </div>

          {:else if current === "年度成就"}
            <h2>留在存档里的高光</h2>
            <p class="muted">今年游玩过的 {s.charts.length} 张谱面中</p>
            <div class="metrics">
              <div class="metric"><small>SSS+</small><b>{s.grades.sssPlus}</b></div>
              <div class="metric"><small>SSS</small><b>{s.grades.sss}</b></div>
              <div class="metric"><small>AP+</small><b>{s.grades.apPlus}</b></div>
              <div class="metric"><small>AP</small><b>{s.grades.ap}</b></div>
              <div class="metric"><small>FC+</small><b>{s.grades.fcPlus}</b></div>
              <div class="metric"><small>FC</small><b>{s.grades.fc}</b></div>
            </div>
            {#if data.topRated}
              <h3>今年的最高单曲 Rating</h3>
              <div class="song"><img src={data.topRated.cover} alt="" on:error={coverNotFound} /><span><strong>{data.topRated.title}</strong><small style={`color:${data.topRated.color}`}>{data.topRated.levelName} {data.topRated.lv}</small></span><em>{data.topRated.ra} RA<br />{fmtAchievement(data.topRated.achievement)}%</em></div>
            {/if}

          {:else if current === "版本与曲风"}
            <h2>耳朵替你做了选择</h2>
            {#each [["常回到的版本", data.versions.slice(0, 6)], ["偏爱的流派", data.genres.slice(0, 6)], ["听得最多的曲师", data.composers]] as [label, rows]}
              <h3>{label}</h3>
              {#each rows as row (typeof row === "string" ? row : row.name)}
                {#if typeof row !== "string"}
                  <div class="dist"><div><strong>{row.name}</strong><span>{row.plays} 次</span></div><i style={`width:${row.percent}%`}></i></div>
                {/if}
              {/each}
            {/each}

          {:else if current === "常玩难度"}
            <h2>你常站在哪个难度</h2>
            {#each data.levels as row}
              <div class="dist"><div><strong>{row.name}</strong><span>{row.plays} 次 · {row.charts} 张谱面 · {row.percent.toFixed(1)}%</span></div><i style={`width:${row.percent}%`}></i></div>
            {/each}

          {:else if current === "B50 曲绘墙"}
            <h2>B50 曲绘墙</h2>
            <p class="muted">旧曲平均 {data.average35.toFixed(1)} · 新曲平均 {data.average15.toFixed(1)}（当前 B50）</p>
            {#each [["B35", data.best35], ["B15", data.best15]] as [label, list]}
              <h3>{label}</h3>
              <div class="wall">
                {#each list as song}
                  {#if typeof song !== "string"}
                    <figure title={`${song.title} · ${song.levelName} ${song.lv} · ${fmtAchievement(song.achievement)}%`} style={`--c:${song.color}`}>
                      <img src={song.cover} alt={song.title} loading="lazy" on:error={coverNotFound} /><figcaption>{song.ra}</figcaption>
                    </figure>
                  {/if}
                {/each}
              </div>
            {/each}

          {:else if current === "只差一点点"}
            <h2>只差一点点</h2>
            <p class="muted">下一次，换你把这点距离走完</p>
            {#each data.near as song}
              <div class="song"><img src={song.cover} alt="" on:error={coverNotFound} /><span><strong>{song.title}</strong><small style={`color:${song.color}`}>{song.levelName} {song.lv} · {fmtAchievement(song.achievement)}%</small></span><em>差 {fmtAchievement(song.gap)}%<br /><b>+{song.gain} RA</b></em></div>
            {/each}

          {:else if current === "足迹与牌友"}
            <h2>走过的地方，遇见的人</h2>
            {#if s.shops.length}<h3>常去机厅</h3>{#each s.shops as x}<div class="row-card line"><span>{x.name}</span><small>{x.plays} 首</small></div>{/each}{/if}
            {#if s.partners.length}<h3>常一起打的人</h3>{#each s.partners as x}<div class="row-card line"><span>{x.name}</span><small>同局 {x.plays} 首</small></div>{/each}{/if}
            <p class="muted">这一页仅自己可见，分享时自动隐藏</p>

          {:else if current === "年度人格"}
            <h2>你的年度人格</h2>
            <div class="persona">
              <strong>{who.title}</strong>
              <div class="tags">{#each who.tags as tag}<span class="chip">#{tag}</span>{/each}</div>
              {#each who.review as line}<p>{line}</p>{/each}
            </div>

          {:else if current === "分享"}
            <h2>把这一年分享出去</h2>
            {#if shareParam}
              {#if report.message}<blockquote>“{report.message}”</blockquote>{/if}
              <button class="btn-primary" type="button" on:click={makePoster} disabled={drawing}>{#if drawing}<Spinner />{/if}生成高清长图</button>
              <a class="btn" href="/annual">查看我的年度报告</a>
            {:else}
              <label class="field"><span class="field-label">写给明年的自己（会显示在长图和分享页）</span>
                <textarea rows="3" maxlength="100" bind:value={message} placeholder="选填，最多 100 字"></textarea></label>
              <button class="btn" type="button" on:click={saveMessage} disabled={savingMessage || message.trim() === report.message}>保存寄语</button>
              <button class="btn-primary" type="button" on:click={makePoster} disabled={drawing}>{#if drawing}<Spinner />{/if}生成高清长图</button>
              <button class="btn" type="button" on:click={copyLink}><Icon icon="solar:link-round-angle-bold-duotone" />复制分享链接</button>
              {#if link}
                <p class="link">{link}</p>
                <button class="btn-ghost btn-sm" type="button" on:click={stopSharing}>关闭分享链接</button>
              {/if}
              <p class="muted">生成长图或复制链接会开启公开分享：拿到链接的人可以看到你的昵称和本年度成绩统计，看不到机厅和同局玩家。</p>
            {/if}
          {/if}
        </div>
      {/key}
    </section>

    <nav class="pager" aria-label="年报翻页">
      <button class="btn" type="button" on:click={() => go(page - 1)} disabled={page === 0}>上一页</button>
      <select aria-label="跳转到页面" value={page} on:change={e => go(Number(e.currentTarget.value))}>
        {#each titles as title, i}<option value={i}>{i + 1} / {titles.length} · {title}</option>{/each}
      </select>
      <button class="btn-primary" type="button" on:click={() => go(page + 1)} disabled={page === titles.length - 1}>下一页</button>
    </nav>
  {/if}

  {#if poster}
    <div class="preview" role="dialog" aria-modal="true" aria-label="年度长图">
      <div class="preview-actions">
        <span>手机可长按图片保存</span>
        <a class="btn btn-primary btn-sm" href={poster} download={`mikunet-maimai-${report?.year}.png`}>下载 PNG</a>
        <button class="btn btn-sm" type="button" on:click={() => poster = ""}>关闭</button>
      </div>
      <img src={poster} alt="个人年度报告长图" />
    </div>
  {/if}
</main>

<style lang="sass">
  .annual
    display: flex
    flex-direction: column
    gap: 14px

  .center
    display: grid
    justify-items: center
    gap: 12px
    padding: 80px 0

  .slide
    min-height: min(72vh, 720px)
    overflow: hidden
    text-align: center
    background-image: radial-gradient(circle at 10% 0%, rgba(53, 240, 222, 0.18), transparent 45%), radial-gradient(circle at 100% 100%, rgba(255, 111, 176, 0.2), transparent 45%)
    scroll-margin-top: 80px

  .content
    display: grid
    grid-template-columns: minmax(0, 1fr)
    gap: 12px
    animation: enter 0.45s ease both

    h1
      margin: 24px 0 0
      font-size: clamp(2rem, 8vw, 3rem)
      line-height: 1.25

    h2, h3, p
      margin: 0

  @keyframes enter
    from
      opacity: 0
      transform: translateX(28px)

  @media (prefers-reduced-motion: reduce)
    .content, .disc img
      animation: none !important

  .kicker
    color: var(--primary)
    font-size: 0.8rem
    font-weight: 700
    letter-spacing: 0.12em

  .name
    font-size: 1.5rem
    font-weight: 700

  .muted
    color: var(--text-3)
    font-size: 0.88rem

  .rating
    display: grid

    small
      color: var(--text-3)
      letter-spacing: 0.2em

    strong
      font-size: clamp(3.5rem, 18vw, 6rem)
      line-height: 1.1
      background: linear-gradient(100deg, #09b8ad, #ff6fb0, #f5a623)
      -webkit-background-clip: text
      background-clip: text
      color: transparent

  .metrics
    display: grid
    grid-template-columns: repeat(3, minmax(0, 1fr))
    gap: 10px

  .metric
    display: grid
    padding: 12px 6px
    border-radius: var(--radius)
    background: var(--surface-2)

    small
      color: var(--text-2)

    b
      font-size: 1.4rem
      color: var(--primary)
      overflow-wrap: anywhere

  .bars
    display: flex
    align-items: flex-end
    gap: 4px
    margin-top: 8px

    &.hours
      gap: 2px

    .bar
      flex: 1
      display: grid
      justify-items: center
      align-content: end
      min-width: 0

      i
        width: 100%
        min-height: 3px
        border-radius: 5px 5px 0 0
        background: var(--primary)

        &.peak
          background: #ff6fb0

      small, span
        font-size: 0.68rem
        color: var(--text-3)
        min-height: 1.2em

  .row-card
    display: grid
    gap: 2px
    padding: 12px 14px
    border-radius: var(--radius)
    background: var(--surface-2)
    text-align: left

    small
      color: var(--text-3)

    &.line
      grid-template-columns: 1fr auto

  .disc
    display: grid
    place-items: center

    img
      width: min(220px, 60vw)
      aspect-ratio: 1
      border-radius: 50%
      border: 10px solid #151a26
      animation: spin 14s linear infinite

  @keyframes spin
    to
      transform: rotate(360deg)

  .chip
    display: inline-block
    padding: 3px 10px
    border-radius: var(--radius-full)
    border: 1px solid var(--c, var(--primary))
    color: var(--c, var(--primary))
    font-size: 0.82rem

  .songs
    display: grid
    gap: 8px

  .song
    display: flex
    align-items: center
    gap: 12px
    padding: 8px
    border-radius: var(--radius)
    background: var(--surface-2)
    text-align: left

    img
      width: 56px
      height: 56px
      border-radius: var(--radius-xs)

    > span
      flex: 1
      display: grid
      min-width: 0

      strong
        overflow: hidden
        white-space: nowrap
        text-overflow: ellipsis

    em
      font-style: normal
      font-size: 0.82rem
      text-align: right
      color: var(--text-2)

  .months
    display: grid
    grid-template-columns: repeat(3, minmax(0, 1fr))
    gap: 10px

  .month
    display: grid
    justify-items: center
    align-content: start
    gap: 3px

    img, .blank
      width: 100%
      aspect-ratio: 1
      border-radius: var(--radius-sm)

    .blank
      display: grid
      place-items: center
      background: var(--surface-2)
      color: var(--text-3)

    strong
      width: 100%
      overflow: hidden
      white-space: nowrap
      text-overflow: ellipsis
      font-size: 0.8rem

    small
      color: var(--text-3)
      font-size: 0.72rem

  .dist
    display: grid
    gap: 4px
    text-align: left

    div
      display: flex
      justify-content: space-between
      gap: 10px
      font-size: 0.9rem

      span
        color: var(--text-2)
        white-space: nowrap

    i
      height: 7px
      min-width: 4px
      border-radius: var(--radius-full)
      background: linear-gradient(90deg, var(--primary), #ff6fb0)

  .wall
    display: grid
    grid-template-columns: repeat(5, minmax(0, 1fr))
    gap: 6px

    figure
      position: relative
      margin: 0
      border: 2px solid var(--c)
      border-radius: var(--radius-xs)
      overflow: hidden

      img
        display: block
        width: 100%
        aspect-ratio: 1

      figcaption
        position: absolute
        right: 0
        bottom: 0
        padding: 0 5px
        background: rgba(0, 0, 0, 0.7)
        color: #fff
        font-size: 0.7rem

  .persona
    display: grid
    gap: 14px

    > strong
      font-size: 2rem
      color: var(--primary)

    .tags
      display: flex
      justify-content: center
      flex-wrap: wrap
      gap: 8px

  .link
    overflow-wrap: anywhere
    user-select: all
    font-size: 0.85rem

  .pager
    display: flex
    gap: 10px

    select
      flex: 1
      min-width: 0

  .preview
    position: fixed
    inset: 0
    z-index: 150
    overflow: auto
    padding: 12px
    background: rgba(0, 0, 0, 0.9)
    text-align: center

    img
      width: min(540px, 100%)
      height: auto

  .preview-actions
    position: sticky
    top: 0
    display: flex
    justify-content: center
    align-items: center
    flex-wrap: wrap
    gap: 10px
    padding: 8px
    color: #fff
</style>
