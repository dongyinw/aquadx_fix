<!-- Annual report: entry switch, validity period and who has viewed it. -->
<script lang="ts">
  import { onMount } from "svelte"
  import Icon from "../ui/Icon.svelte"
  import Spinner from "../ui/Spinner.svelte"
  import TrendChart from "./TrendChart.svelte"
  import { ANNUAL } from "../../libs/sdk"
  import type { AnnualConfig, AnnualViews } from "../../libs/sdk"
  import { refreshAnnualStatus } from "../../libs/annual"
  import { errorMessage, toast } from "../../libs/toast"

  let form: AnnualConfig | null = null
  let saved: AnnualConfig | null = null
  let views: AnnualViews | null = null
  let loading = false
  let saving = false

  // Times are Beijing time, the same clock the server uses.
  const beijingNow = () => new Date().toLocaleString("sv-SE", { timeZone: "Asia/Shanghai" })
  const inputDate = (date: string) => date.slice(0, 16).replace(" ", "T")
  const serverDate = (date: string) => date ? `${date.replace("T", " ")}${date.length === 16 ? ":00" : ""}` : ""
  // The picker has no seconds; the chosen last minute counts in full.
  const endOfMinute = (date: string) => date.replace(/:00$/, ":59")
  const time = (value: string | null) => value ? value.slice(0, 16).replace("T", " ") : "—"

  function state(c: AnnualConfig) {
    if (!c.enabled) return { text: "已关闭", tone: "" }
    const now = beijingNow()
    if (c.startDate && now < c.startDate) return { text: "未开始", tone: "warning" }
    if (c.endDate && now > c.endDate) return { text: "已结束", tone: "" }
    return { text: "进行中", tone: "success" }
  }

  function adopt(c: AnnualConfig) {
    saved = c
    form = { ...c, startDate: inputDate(c.startDate), endDate: inputDate(c.endDate), dataStart: inputDate(c.dataStart), dataEnd: inputDate(c.dataEnd) }
  }

  async function load() {
    loading = true
    try {
      adopt(await ANNUAL.adminConfig())
      views = await ANNUAL.adminViews(saved!.year)
    } catch (e) { toast.error(errorMessage(e)) } finally { loading = false }
  }

  async function submit() {
    if (!form) return
    saving = true
    try {
      adopt(await ANNUAL.adminSave({ ...form, year: Number(form.year), startDate: serverDate(form.startDate), endDate: serverDate(form.endDate), dataStart: serverDate(form.dataStart), dataEnd: endOfMinute(serverDate(form.dataEnd)) }))
      toast.success("年度报告设置已保存")
      await refreshAnnualStatus()
      views = await ANNUAL.adminViews(saved!.year)
    } catch (e) { toast.error(errorMessage(e)) } finally { saving = false }
  }

  onMount(load)
</script>

<section class="annual-admin">
  <div class="toolbar">
    <h2>年度报告</h2>
    <button class="btn-ghost btn-sm" type="button" on:click={load} disabled={loading} title="刷新">{#if loading}<Spinner />{:else}<Icon icon="solar:refresh-bold" />{/if}</button>
    <a class="btn btn-sm" href="/annual">预览我的年报</a>
  </div>
  <p class="hint">开启且处于有效期内时，导航栏和首页显示入口，玩家可以查看和分享。时间为北京时间，留空表示不限。活动未开放时管理员仍可预览（不计入人数）。</p>

  {#if form && saved}
    <form class="card editor" on:submit|preventDefault={submit}>
      <div class="head"><strong>年报设置</strong><span class={`badge ${state(saved).tone}`}>{state(saved).text}</span></div>
      <label class="check"><input type="checkbox" class="switch" bind:checked={form.enabled} />开启年度报告入口</label>
      <div class="fields">
        <label class="field"><span class="field-label">报告年份</span><input type="number" min="2015" max="2100" required bind:value={form.year} /></label>
        <label class="field"><span class="field-label">入口开始时间</span><input type="datetime-local" bind:value={form.startDate} /></label>
        <label class="field"><span class="field-label">入口结束时间</span><input type="datetime-local" bind:value={form.endDate} /></label>
        <label class="field"><span class="field-label">数据采集开始</span><input type="datetime-local" bind:value={form.dataStart} /></label>
        <label class="field"><span class="field-label">数据采集结束</span><input type="datetime-local" bind:value={form.dataEnd} /></label>
      </div>
      <p class="hint">数据采集时间决定统计哪段时间内的游玩记录，最长一年。留空则为报告年份的 1 月 1 日 00:00 至 12 月 31 日 23:59。</p>
      <button class="btn-primary" type="submit" disabled={saving}>{#if saving}<Spinner />{/if}保存</button>
    </form>
  {/if}

  {#if views}
    <div class="stats">
      <div class="card"><small>查看人数</small><strong>{views.viewers}</strong></div>
      <div class="card"><small>今日新增</small><strong>{views.newToday}</strong></div>
      <div class="card"><small>查看次数</small><strong>{views.views}</strong></div>
      <div class="card"><small>开启分享</small><strong>{views.shared}</strong></div>
      <div class="card"><small>分享页访问</small><strong>{views.shareViews}</strong></div>
    </div>

    {#if views.daily.length > 1}
      <div class="card">
        <strong>每日新增查看人数</strong>
        <TrendChart labels={views.daily.map(d => d.date)} series={[{ name: "新增人数", values: views.daily.map(d => d.viewers), color: "var(--primary)" }]} />
      </div>
    {/if}

    <div class="card recent">
      <strong>{views.year} 年报最近查看（最多 100 人）</strong>
      <table>
        <thead><tr><th>玩家</th><th>查看次数</th><th>分享访问</th><th>首次查看</th><th>最近查看</th></tr></thead>
        <tbody>
          {#each views.recent as row (row.auId)}
            <tr><td><a href={`/u/${row.username}`}>{row.username}</a></td><td>{row.viewCount}</td><td>{row.shareViewCount}</td><td>{time(row.firstViewedAt)}</td><td>{time(row.lastViewedAt)}</td></tr>
          {:else}
            <tr><td colspan="5">还没有人查看</td></tr>
          {/each}
        </tbody>
      </table>
    </div>
  {/if}
</section>

<style lang="sass">
  .annual-admin
    display: grid
    grid-template-columns: minmax(0, 1fr)
    gap: 14px
    padding: 20px 0

  .toolbar
    display: flex
    align-items: center
    gap: 12px

    h2
      margin: 0 auto 0 0
      font-size: 20px

  .hint
    margin: 0
    opacity: 0.7

  .editor
    display: grid
    gap: 12px

  .head, .check
    display: flex
    align-items: center
    gap: 10px

  .fields
    display: grid
    grid-template-columns: repeat(auto-fit, minmax(200px, 1fr))
    gap: 12px

  .stats
    display: grid
    grid-template-columns: repeat(auto-fit, minmax(130px, 1fr))
    gap: 12px

    .card
      display: grid
      gap: 4px

    strong
      font-size: 1.8rem

  .recent
    overflow-x: auto

    table
      width: 100%
      border-collapse: collapse
      white-space: nowrap

    th, td
      padding: 8px 10px
      text-align: left
      border-bottom: 1px solid var(--surface-3)
</style>
