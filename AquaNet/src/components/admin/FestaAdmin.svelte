<!-- maimai DX Festa: the master switch, the festas cabinets receive, their side standings and which circle is on which side. -->
<script lang="ts">
  import { onMount } from "svelte"
  import Icon from "../ui/Icon.svelte"
  import Spinner from "../ui/Spinner.svelte"
  import { FEATURES, FESTA_ADMIN } from "../../libs/sdk"
  import type { Festa, FestaCircle, FestaInput, FestaStatus } from "../../libs/sdk"
  import { errorMessage, toast } from "../../libs/toast"
  import { confirmDialog } from "../../libs/confirm"

  const SWITCH_KEY = "mai2Festa"
  const statusText: Record<FestaStatus, string> = { upcoming: "未开始", open: "进行中", result: "结算展示中", ended: "已结束" }
  const sideTones = ["tone-red", "tone-blue", "tone-yellow"]

  let festas: Festa[] = []
  let switchOn = false
  let switchLoaded = false
  let loading = false
  let saving = false
  let form: (Omit<FestaInput, "sideIds"> & { sides: [number, number, number] }) | null = null
  let circlesOf: Festa | null = null
  let circles: FestaCircle[] = []
  let circlesLoading = false

  // Cabinets use Beijing time, and so does this page.
  const tokyo = (offsetDays = 0) => new Date(Date.now() + offsetDays * 86_400_000).toLocaleString("sv-SE", { timeZone: "Asia/Tokyo" }).slice(0, 16).replace(" ", "T")
  const inputDate = (date: string) => date.slice(0, 19).replace(" ", "T")
  const serverDate = (date: string) => (date.length === 16 ? `${date}:00` : date).replace("T", " ")
  const fmt = (n: number) => n.toLocaleString("zh-CN")

  async function load() {
    loading = true
    try {
      const [list, switches] = await Promise.all([FESTA_ADMIN.list(), FEATURES.adminList()])
      festas = list
      switchOn = switches.find(s => s.key === SWITCH_KEY)?.enabled ?? false
      switchLoaded = true
      if (circlesOf) circlesOf = festas.find(f => f.id === circlesOf?.id) ?? null
    } catch (e) { toast.error(errorMessage(e)) } finally { loading = false }
  }

  async function toggleSwitch() {
    const next = !switchOn
    const ok = await confirmDialog(next
      ? { title: "开启 Festa", message: "开启后，机台在下次刷新活动列表时开始显示下面设置的 Festa，玩家游玩会累积积分。", confirmText: "开启" }
      : { title: "关闭 Festa", message: "关闭后机台不再显示 Festa，也不再累积积分。已有积分和设置都会保留。", confirmText: "关闭", danger: true })
    if (!ok) return
    saving = true
    try {
      const list = await FEATURES.adminSet(SWITCH_KEY, next)
      switchOn = list.find(s => s.key === SWITCH_KEY)?.enabled ?? next
      toast.success(switchOn ? "Festa 已开启" : "Festa 已关闭")
    } catch (e) { toast.error(errorMessage(e)) } finally { saving = false }
  }

  function create() {
    form = {
      id: 0, name: "", openEventId: 0, resultEventId: 0, sides: [0, 0, 0],
      startDate: tokyo(), endDate: tokyo(14), resultEndDate: tokyo(21), rallyPeriod: false, circleJoinNotAllowed: false,
    }
  }
  function edit(f: Festa) {
    form = {
      id: f.id, name: f.name, openEventId: f.openEventId, resultEventId: f.resultEventId,
      sides: [f.sideIds[0] ?? 0, f.sideIds[1] ?? 0, f.sideIds[2] ?? 0],
      startDate: inputDate(f.startDate), endDate: inputDate(f.endDate), resultEndDate: inputDate(f.resultEndDate),
      rallyPeriod: f.rallyPeriod, circleJoinNotAllowed: f.circleJoinNotAllowed,
    }
  }

  async function submit() {
    if (!form) return
    const sides = form.sides.map(Number)
    if (!form.name.trim()) return toast.error("请填写名称")
    if (!(Number(form.openEventId) > 0) || !(Number(form.resultEventId) > 0)) return toast.error("请填写开放活动 ID 和结算活动 ID")
    if (sides.some(s => !(s > 0)) || new Set(sides).size !== 3) return toast.error("请填写 3 个不同的阵营 ID")
    if (!(form.startDate < form.endDate && form.endDate < form.resultEndDate)) return toast.error("时间需满足：开始 < 结束 < 结算结束")
    saving = true
    try {
      const { sides: _, ...rest } = form
      await FESTA_ADMIN.save({
        ...rest, openEventId: Number(form.openEventId), resultEventId: Number(form.resultEventId), sideIds: sides,
        startDate: serverDate(form.startDate), endDate: serverDate(form.endDate), resultEndDate: serverDate(form.resultEndDate),
      })
      toast.success("Festa 已保存")
      form = null
      await load()
    } catch (e) { toast.error(errorMessage(e)) } finally { saving = false }
  }

  async function remove(f: Festa) {
    if (!await confirmDialog({ title: "删除 Festa", message: `确定删除「${f.name}」吗？所有圈子的阵营和玩家在这个 Festa 里的积分都会一起删除，无法恢复。`, confirmText: "删除", danger: true })) return
    saving = true
    try {
      await FESTA_ADMIN.remove(f.id)
      if (form?.id === f.id) form = null
      if (circlesOf?.id === f.id) circlesOf = null
      toast.success("Festa 已删除")
      await load()
    } catch (e) { toast.error(errorMessage(e)) } finally { saving = false }
  }

  async function showCircles(f: Festa) {
    if (circlesOf?.id === f.id) { circlesOf = null; return }
    circlesOf = f
    await loadCircles()
  }
  async function loadCircles() {
    if (!circlesOf) return
    circlesLoading = true
    try { circles = await FESTA_ADMIN.circles(circlesOf.id) } catch (e) { toast.error(errorMessage(e)) } finally { circlesLoading = false }
  }

  async function moveCircle(c: FestaCircle, sideId: number) {
    if (!circlesOf || sideId === c.sideId) return
    if (!await confirmDialog({ title: "调整阵营", message: `把圈子「${c.circleName}」调到阵营 ${sideId}？它已获得的 ${fmt(c.point)} 积分会一起计入新阵营。`, confirmText: "调整" })) {
      circles = [...circles]
      return
    }
    saving = true
    try {
      await FESTA_ADMIN.setCircleSide(circlesOf.id, c.circleId, sideId)
      toast.success("阵营已调整")
      await Promise.all([load(), loadCircles()])
    } catch (e) { toast.error(errorMessage(e)) } finally { saving = false }
  }

  onMount(load)
</script>

<section class="festa">
  <div class="toolbar">
    <h2>Festa 管理</h2>
    <button class="btn-ghost btn-sm" type="button" on:click={load} disabled={loading} title="刷新">{#if loading}<Spinner />{:else}<Icon icon="solar:refresh-bold" />{/if}</button>
    <button class="btn-primary btn-sm" type="button" on:click={create}><Icon icon="solar:add-circle-bold" />新增 Festa</button>
  </div>

  <div class="card master" class:off={!switchOn}>
    <span class="tile-icon tone-blue"><Icon icon="solar:flag-bold-duotone" /></span>
    <div class="copy">
      <strong>Festa 总开关</strong>
      <small>{switchOn ? "已开启：机台会按下面的设置开放 Festa。" : "已关闭：机台不显示 Festa，也不累积积分；下面的设置和已有积分都会保留。"}</small>
    </div>
    <label class="toggle">
      <span class="state">{switchOn ? "已开启" : "已关闭"}</span>
      <input type="checkbox" class="switch" checked={switchOn} disabled={saving || !switchLoaded} on:click|preventDefault={toggleSwitch} aria-label="Festa 总开关" />
    </label>
  </div>

  <p class="hint">
    活动 ID 和阵营 ID 要与机台数据 <code>festa/festaXXXXXX/Festa.xml</code> 一致：<code>openEventId</code> 是开放活动，<code>resultEventId</code> 是结算活动，<code>festaSide01–03</code> 是三个阵营。
    这两个活动只由这里控制，不需要在「活动管理」里另外添加。玩家要先加入圈子才能参加；圈子第一次参加时会自动分到圈子最少的阵营。时间按日本时间（北京时间加 1 小时），机台刷新活动列表后生效。
  </p>

  {#if form}
    <form class="editor card" on:submit|preventDefault={submit}>
      <h3>{form.id ? `编辑「${form.name}」` : "新增 Festa"}</h3>
      <div class="fields">
        <label class="field wide"><span class="field-label">名称</span><input type="text" maxlength="64" bind:value={form.name} placeholder="仅在后台显示" required /></label>
        <label class="field"><span class="field-label">开放活动 ID</span><input type="number" min="1" max="2147483647" bind:value={form.openEventId} required /><small class="field-hint">Festa.xml 的 openEventId</small></label>
        <label class="field"><span class="field-label">结算活动 ID</span><input type="number" min="1" max="2147483647" bind:value={form.resultEventId} required /><small class="field-hint">Festa.xml 的 resultEventId</small></label>
        {#each [0, 1, 2] as i}
          <label class="field"><span class="field-label">阵营 {i + 1} ID</span><input type="number" min="1" bind:value={form.sides[i]} required /><small class="field-hint">festaSide0{i + 1}</small></label>
        {/each}
        <label class="field"><span class="field-label">开始时间</span><input type="datetime-local" bind:value={form.startDate} required /></label>
        <label class="field"><span class="field-label">结束时间</span><input type="datetime-local" bind:value={form.endDate} required /><small class="field-hint">之后不再累积积分</small></label>
        <label class="field"><span class="field-label">结算结束时间</span><input type="datetime-local" bind:value={form.resultEndDate} required /><small class="field-hint">结算画面和奖励展示到这时</small></label>
      </div>
      <div class="checks">
        <label><input type="checkbox" bind:checked={form.rallyPeriod} />集结期（Rally）：按阵营在本店的排名额外给积分</label>
        <label><input type="checkbox" bind:checked={form.circleJoinNotAllowed} />期间禁止在机台上加入圈子</label>
      </div>
      <div class="actions"><button class="btn-primary" type="submit" disabled={saving}>{#if saving}<Spinner />{/if}保存</button><button class="btn-ghost" type="button" on:click={() => form = null}>取消</button></div>
    </form>
  {/if}

  <div class="list">
    {#each festas as f (f.id)}
      <article class="card item">
        <div class="head">
          <strong>{f.name}</strong>
          <span class="badge" class:success={f.status === "open"} class:warning={f.status === "upcoming"} class:primary={f.status === "result"}>{statusText[f.status]}</span>
        </div>
        <span class="period">{f.startDate} → {f.endDate}<span class="subtle">，结算到 {f.resultEndDate}</span></span>
        <small class="subtle mono">开放 {f.openEventId} · 结算 {f.resultEventId}{f.rallyPeriod ? " · 集结期" : ""}{f.circleJoinNotAllowed ? " · 禁止入圈" : ""}</small>
        <div class="sides">
          {#each f.sides as side, i (side.sideId)}
            <div class="side">
              <span class="label"><span class="dot {sideTones[i]}"></span>阵营 {side.sideId}{#if side.point > 0 && side.rank === 1}<Icon icon="solar:crown-bold" />{/if}</span>
              <div class="bar"><span class="{sideTones[i]}" style="width: {side.percent}%"></span></div>
              <span class="num">{side.percent}% · {fmt(side.point)} 分 · {side.circleCount} 圈</span>
            </div>
          {/each}
        </div>
        <small class="subtle">{f.circleCount} 个圈子 · {f.playerCount} 名玩家参加</small>
        <div class="actions">
          <button class="btn-ghost btn-sm" type="button" disabled={saving} on:click={() => showCircles(f)}><Icon icon="solar:users-group-rounded-bold-duotone" />{circlesOf?.id === f.id ? "收起圈子" : "圈子"}</button>
          <button class="btn-ghost btn-sm" type="button" disabled={saving} on:click={() => edit(f)}><Icon icon="solar:pen-bold-duotone" />编辑</button>
          <button class="btn-ghost btn-sm" type="button" disabled={saving} on:click={() => remove(f)}><Icon icon="solar:trash-bin-trash-bold-duotone" />删除</button>
        </div>
      </article>
    {:else}
      <p class="subtle">{loading ? "加载中…" : "还没有 Festa，点「新增 Festa」添加"}</p>
    {/each}
  </div>

  {#if circlesOf}
    <div class="card circles">
      <div class="toolbar">
        <h3>「{circlesOf.name}」的圈子</h3>
        <button class="btn-ghost btn-sm" type="button" on:click={loadCircles} disabled={circlesLoading} title="刷新">{#if circlesLoading}<Spinner />{:else}<Icon icon="solar:refresh-bold" />{/if}</button>
      </div>
      {#if circles.length}
        <div class="table-wrap flush">
          <table class="data-table">
            <thead><tr><th>圈子</th><th>阵营</th><th>阵营内排名</th><th>积分</th><th>最后得分</th></tr></thead>
            <tbody>
              {#each circles as c (c.circleId)}
                <tr>
                  <td>{c.circleName}<small class="subtle mono"> #{c.circleId}</small></td>
                  <td>
                    <select value={c.sideId} disabled={saving} on:change={e => moveCircle(c, Number(e.currentTarget.value))} aria-label={`${c.circleName}的阵营`}>
                      {#each circlesOf.sideIds as side}<option value={side}>阵营 {side}</option>{/each}
                    </select>
                  </td>
                  <td class="num">{c.rank}</td>
                  <td class="num">{fmt(c.point)}</td>
                  <td class="num">{c.recordDate || "—"}</td>
                </tr>
              {/each}
            </tbody>
          </table>
        </div>
      {:else}
        <p class="subtle">{circlesLoading ? "加载中…" : "还没有圈子参加"}</p>
      {/if}
    </div>
  {/if}
</section>

<style lang="sass">
  .festa
    display: grid
    gap: 14px
    padding: 20px 0

  .toolbar, .actions
    display: flex
    align-items: center
    gap: 12px

  .toolbar h2, .toolbar h3
    margin: 0 auto 0 0

  .toolbar h2
    font-size: 20px

  .hint
    margin: 0
    opacity: 0.75
    line-height: 1.6

  .master
    display: flex
    align-items: center
    gap: 14px

    &.off
      background: var(--surface-2)

    .copy
      display: grid
      gap: 3px
      flex: 1
      min-width: 0

      small
        color: var(--text-2)

  .toggle
    display: flex
    align-items: center
    gap: 10px

    .state
      color: var(--text-2)
      font-size: 0.86rem

  .editor
    display: grid
    gap: 12px

    h3
      margin: 0

  .fields
    display: grid
    grid-template-columns: repeat(auto-fit, minmax(190px, 1fr))
    gap: 12px

    .wide
      grid-column: 1 / -1

  .checks
    display: grid
    gap: 8px

    label
      display: flex
      align-items: center
      gap: 8px

  .list
    display: grid
    grid-template-columns: repeat(auto-fill, minmax(340px, 1fr))
    gap: 10px

  .item
    display: grid
    gap: 8px
    padding: 12px 14px

    .head
      display: flex
      align-items: center
      gap: 8px

      strong
        margin-right: auto
        font-size: 1.05rem

    .period
      color: var(--text-2)
      font-size: 0.86rem
      font-variant-numeric: tabular-nums

    .actions
      flex-wrap: wrap
      gap: 8px

  .sides
    display: grid
    gap: 6px

  .side
    display: grid
    grid-template-columns: 96px 1fr auto
    align-items: center
    gap: 8px
    font-size: 0.84rem

    .label
      display: inline-flex
      align-items: center
      gap: 6px

    .num
      color: var(--text-2)
      font-variant-numeric: tabular-nums

  .dot
    width: 8px
    height: 8px
    border-radius: 50%
    background: currentColor

  .bar
    height: 8px
    border-radius: 999px
    background: var(--surface-2)
    overflow: hidden

    span
      display: block
      height: 100%
      background: currentColor

  .tone-red
    color: #ef5b6b

  .tone-blue
    color: #4c8dff

  .tone-yellow
    color: #f2b632

  .circles
    display: grid
    gap: 12px

    select
      min-width: 110px

  @media (max-width: 760px)
    .master
      flex-wrap: wrap

    .side
      grid-template-columns: 1fr
</style>
