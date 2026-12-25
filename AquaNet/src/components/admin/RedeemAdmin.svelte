<!-- Give collectables to accounts, or make redeem codes for them. -->
<script lang="ts">
  import { onMount } from "svelte"
  import Icon from "../ui/Icon.svelte"
  import Spinner from "../ui/Spinner.svelte"
  import CollectablePicker from "./CollectablePicker.svelte"
  import { REDEEM } from "../../libs/sdk"
  import type { GrantItem, GrantOutcome, RedeemCode, RedeemLogEntry } from "../../libs/sdk"
  import { errorMessage, toast } from "../../libs/toast"
  import { TICKET, kindName } from "../../libs/redeem"
  import { confirmDialog } from "../../libs/confirm"

  type Tab = "make" | "codes" | "logs"
  const tabs: { id: Tab, label: string, icon: string }[] = [
    { id: "make", label: "发放 / 生成", icon: "solar:gift-bold-duotone" },
    { id: "codes", label: "兑换码", icon: "solar:ticket-bold-duotone" },
    { id: "logs", label: "记录", icon: "solar:history-bold-duotone" },
  ]
  const MAX_ITEMS = 50

  let tab: Tab = "make"
  let busy = false

  let items: GrantItem[] = []
  let mode: "code" | "grant" = "code"
  let note = ""
  let count = 1
  let maxUses = 1
  let expires = ""
  let usernames = ""
  let created: RedeemCode[] = []
  let outcomes: GrantOutcome[] = []

  let codes: RedeemCode[] = []
  let codeQuery = ""
  let codePage = 0
  let codePages = 0
  let codeTotal = 0
  let selected = new Set<number>()

  let logs: RedeemLogEntry[] = []
  let logUser = ""
  let logCode: RedeemCode | null = null
  let logPage = 0
  let logPages = 0
  let logTotal = 0
  let loading = false

  const time = (ms: number | null) => ms ? new Date(ms).toLocaleString("zh-CN", { hour12: false }) : ""
  const describe = (item: GrantItem) => `${kindName(item.kind)} ${item.name ? `「${item.name}」` : ""}#${item.id}${item.kind === TICKET ? ` × ${item.amount}` : ""}`

  $: names = [...new Set(usernames.split(/[\s,，;；]+/).filter(Boolean))]
  $: canSubmit = items.length > 0 && !busy && (mode === "grant" ? names.length > 0 : count >= 1 && count <= 500 && maxUses >= 0)

  function add(item: GrantItem) {
    const same = items.find(other => other.kind === item.kind && other.id === item.id)
    if (same) {
      if (item.kind !== TICKET) return toast.info("已经在清单里了")
      same.amount = item.amount
      items = items
      return
    }
    if (items.length >= MAX_ITEMS) return toast.error(`一次最多 ${MAX_ITEMS} 个物品`)
    items = [...items, item]
  }

  async function submit() {
    if (!canSubmit) return
    if (mode === "grant" && !await confirmDialog({
      title: "发放收藏品",
      message: `把 ${items.length} 个物品发放给 ${names.length} 个账号：${names.slice(0, 10).join("、")}${names.length > 10 ? " 等" : ""}`,
      confirmText: "确认发放",
    })) return
    busy = true
    created = []
    outcomes = []
    try {
      if (mode === "code") {
        created = await REDEEM.create({ items, count, maxUses, expiresAt: expires ? new Date(expires).getTime() : null, note: note.trim() })
        toast.success(`已生成 ${created.length} 个兑换码`)
      } else {
        outcomes = await REDEEM.grant({ items, usernames: names, note: note.trim() })
        const failed = outcomes.filter(item => !item.success).length
        if (failed) toast.warning(`${outcomes.length - failed} 个账号发放成功，${failed} 个失败`)
        else toast.success("已发放，玩家下次登录机台后生效")
      }
    } catch (e) { toast.error(errorMessage(e)) } finally { busy = false }
  }

  async function copy(list: RedeemCode[]) {
    try {
      await navigator.clipboard.writeText(list.map(item => item.code).join("\n"))
      toast.success(`已复制 ${list.length} 个兑换码`)
    } catch { toast.error("复制失败，请手动选择文字复制") }
  }

  async function loadCodes(page = 0) {
    loading = true
    try {
      const result = await REDEEM.list(codeQuery.trim(), page)
      codes = result.rows
      codePage = page
      codePages = result.pages
      codeTotal = result.total
      selected = new Set()
    } catch (e) { toast.error(errorMessage(e)) } finally { loading = false }
  }

  async function loadLogs(page = 0) {
    loading = true
    try {
      const result = await REDEEM.logs(logCode?.id ?? null, logUser.trim(), page)
      logs = result.rows
      logPage = page
      logPages = result.pages
      logTotal = result.total
    } catch (e) { toast.error(errorMessage(e)) } finally { loading = false }
  }

  function open(next: Tab) {
    tab = next
    if (next === "codes") void loadCodes()
    if (next === "logs") { logCode = null; void loadLogs() }
  }

  function showUses(item: RedeemCode) {
    tab = "logs"
    logCode = item
    logUser = ""
    void loadLogs()
  }

  function state(item: RedeemCode) {
    if (!item.enabled) return { text: "已停用", tone: "" }
    if (item.expiresAt && item.expiresAt <= Date.now()) return { text: "已过期", tone: "" }
    if (item.maxUses && item.usedCount >= item.maxUses) return { text: "已用完", tone: "" }
    return { text: "可用", tone: "success" }
  }

  function toggleSelected(id: number) {
    if (selected.has(id)) selected.delete(id)
    else selected.add(id)
    selected = selected
  }
  $: allSelected = codes.length > 0 && codes.every(item => selected.has(item.id))
  $: chosen = codes.filter(item => selected.has(item.id))

  async function setEnabled(enabled: boolean) {
    busy = true
    try {
      await REDEEM.setEnabled([...selected], enabled)
      toast.success(enabled ? "已启用" : "已停用")
      await loadCodes(codePage)
    } catch (e) { toast.error(errorMessage(e)) } finally { busy = false }
  }

  async function remove() {
    if (!await confirmDialog({ title: "删除兑换码", message: `确定删除选中的 ${selected.size} 个兑换码吗？玩家已经兑换的收藏品和兑换记录会保留。`, confirmText: "删除", danger: true })) return
    busy = true
    try {
      await REDEEM.remove([...selected])
      toast.success("兑换码已删除")
      await loadCodes(allSelected ? Math.max(0, codePage - 1) : codePage)
    } catch (e) { toast.error(errorMessage(e)) } finally { busy = false }
  }

  /** Pre-filled when the admin comes from a user page. */
  export let username = ""
  onMount(() => {
    if (username) { mode = "grant"; usernames = username }
  })
</script>

<section class="redeem">
  <div class="toolbar">
    <h2>兑换码与发放</h2>
    <div class="segmented">
      {#each tabs as item (item.id)}<button type="button" class:active={tab === item.id} aria-pressed={tab === item.id} on:click={() => open(item.id)}><Icon icon={item.icon} />{item.label}</button>{/each}
    </div>
  </div>

  {#if tab === "make"}
    <p class="hint">先选好要给的舞萌 DX 收藏品，再生成兑换码让玩家自行兑换，或直接发放到账号。</p>
    <div class="columns">
      <section class="card stack">
        <h3>1. 选择收藏品</h3>
        <CollectablePicker on:pick={e => add(e.detail)} />
      </section>

      <div class="stack side">
        <section class="card stack">
          <h3>清单（{items.length}）</h3>
          <ul class="chosen">
            {#each items as item (`${item.kind}/${item.id}`)}
              <li>
                <span class="copy"><strong>{item.name ?? "自定义 ID（不在列表中）"}</strong><small>{kindName(item.kind)} · ID {item.id}{item.kind === TICKET ? ` · ${item.amount} 张` : ""}</small></span>
                <button class="btn-ghost btn-sm" type="button" aria-label="移除" title="移除" on:click={() => items = items.filter(other => other !== item)}><Icon icon="solar:close-circle-bold" /></button>
              </li>
            {:else}
              <li class="subtle">还没有选择</li>
            {/each}
          </ul>
          {#if items.some(item => !item.name)}<small class="field-hint">自定义 ID 不会检查是否存在。玩家游戏版本里没有的收藏品可能不显示。</small>{/if}
        </section>

        <form class="card stack" on:submit|preventDefault={submit}>
          <h3>2. 发放方式</h3>
          <div class="segmented">
            <button type="button" class:active={mode === "code"} aria-pressed={mode === "code"} on:click={() => mode = "code"}>生成兑换码</button>
            <button type="button" class:active={mode === "grant"} aria-pressed={mode === "grant"} on:click={() => mode = "grant"}>直接发放</button>
          </div>
          {#if mode === "code"}
            <div class="fields">
              <label class="field"><span class="field-label">生成数量</span><input type="number" min="1" max="500" step="1" required bind:value={count} /></label>
              <label class="field"><span class="field-label">每个码可用人数</span><input type="number" min="0" max="1000000" step="1" required bind:value={maxUses} /><small class="field-hint">0 为不限；每个账号只能用一次</small></label>
              <label class="field"><span class="field-label">过期时间（可不填）</span><input type="datetime-local" bind:value={expires} /></label>
            </div>
          {:else}
            <label class="field"><span class="field-label">用户名（可填多个，用空格、逗号或换行分隔）</span><textarea rows="3" bind:value={usernames}></textarea><small class="field-hint">{names.length} 个账号，最多 100 个</small></label>
          {/if}
          <label class="field"><span class="field-label">备注（仅管理员可见）</span><input maxlength="100" bind:value={note} placeholder="例如：圣诞活动" /></label>
          <button class="btn-primary" type="submit" disabled={!canSubmit}>{#if busy}<Spinner />{:else}<Icon icon="solar:gift-bold-duotone" />{/if}{mode === "code" ? "生成兑换码" : "发放"}</button>
        </form>

        {#if created.length}
          <section class="card stack">
            <div class="head"><h3>新生成的兑换码（{created.length}）</h3><button class="btn-sm" type="button" on:click={() => copy(created)}><Icon icon="solar:copy-bold-duotone" />全部复制</button></div>
            <textarea class="mono" readonly rows={Math.min(10, created.length + 1)} value={created.map(item => item.code).join("\n")} aria-label="新生成的兑换码"></textarea>
          </section>
        {/if}
        {#if outcomes.length}
          <section class="card stack">
            <h3>发放结果</h3>
            <ul class="chosen">
              {#each outcomes as item (item.username)}
                <li><span class="copy"><strong>{item.username}</strong><small>{item.success ? (item.items?.some(entry => entry.alreadyOwned) ? `成功，其中 ${item.items.filter(entry => entry.alreadyOwned).length} 个原本就有` : "成功") : item.message}</small></span><span class="badge" class:success={item.success}>{item.success ? "已发放" : "失败"}</span></li>
              {/each}
            </ul>
          </section>
        {/if}
      </div>
    </div>

  {:else if tab === "codes"}
    <form class="search-row" on:submit|preventDefault={() => loadCodes()}>
      <input type="search" placeholder="按兑换码或备注搜索" bind:value={codeQuery} aria-label="搜索兑换码" />
      <button type="submit" disabled={loading}>{#if loading}<Spinner />{:else}<Icon icon="solar:magnifer-bold-duotone" />{/if}搜索</button>
    </form>
    <div class="actions">
      <span class="subtle">共 {codeTotal} 个 · 已选 {selected.size}</span>
      <button class="btn-ghost btn-sm" type="button" disabled={!selected.size} on:click={() => copy(chosen)}><Icon icon="solar:copy-bold-duotone" />复制</button>
      <button class="btn-ghost btn-sm" type="button" disabled={!selected.size || busy} on:click={() => setEnabled(false)}>停用</button>
      <button class="btn-ghost btn-sm" type="button" disabled={!selected.size || busy} on:click={() => setEnabled(true)}>启用</button>
      <button class="btn-ghost btn-sm" type="button" disabled={!selected.size || busy} on:click={remove}><Icon icon="solar:trash-bin-trash-bold-duotone" />删除</button>
    </div>
    <div class="table-wrap">
      <table class="data-table table-cards">
        <thead><tr><th><input type="checkbox" checked={allSelected} aria-label="全选本页" on:change={() => selected = new Set(allSelected ? [] : codes.map(item => item.id))} /></th><th>兑换码</th><th>内容</th><th>已用</th><th>状态</th><th>过期时间</th><th>创建</th></tr></thead>
        <tbody>
          {#each codes as item (item.id)}
            {@const current = state(item)}
            <tr>
              <td data-label="选择"><input type="checkbox" checked={selected.has(item.id)} aria-label={`选择 ${item.code}`} on:change={() => toggleSelected(item.id)} /></td>
              <td data-label="兑换码"><span class="mono code">{item.code}</span>{#if item.note}<br /><small class="subtle">{item.note}</small>{/if}</td>
              <td data-label="内容"><small class="contents-text">{item.items.slice(0, 3).map(describe).join("、")}{item.items.length > 3 ? ` 等 ${item.items.length} 项` : ""}</small></td>
              <td data-label="已用"><button class="btn-ghost btn-sm" type="button" title="查看谁兑换了" on:click={() => showUses(item)}>{item.usedCount} / {item.maxUses || "不限"}</button></td>
              <td data-label="状态"><span class="badge" class:success={current.tone === "success"}>{current.text}</span></td>
              <td data-label="过期时间">{time(item.expiresAt) || "不过期"}</td>
              <td data-label="创建"><small>{time(item.createdAt)}{#if item.createdBy}<br />{item.createdBy}{/if}</small></td>
            </tr>
          {:else}
            <tr><td colspan="7" class="subtle">{loading ? "加载中…" : "没有兑换码"}</td></tr>
          {/each}
        </tbody>
      </table>
    </div>
    {#if codePages > 1}
      <div class="pager"><button class="btn-sm" type="button" disabled={loading || codePage === 0} on:click={() => loadCodes(codePage - 1)}>上一页</button><span>{codePage + 1} / {codePages}</span><button class="btn-sm" type="button" disabled={loading || codePage + 1 >= codePages} on:click={() => loadCodes(codePage + 1)}>下一页</button></div>
    {/if}

  {:else}
    {#if logCode}
      <div class="actions"><span>兑换码 <span class="mono">{logCode.code}</span> 的兑换记录</span><button class="btn-ghost btn-sm" type="button" on:click={() => open("logs")}>查看全部记录</button></div>
    {:else}
      <form class="search-row" on:submit|preventDefault={() => loadLogs()}>
        <input type="search" placeholder="按用户名筛选（完整用户名）" bind:value={logUser} aria-label="按用户名筛选" />
        <button type="submit" disabled={loading}>{#if loading}<Spinner />{:else}<Icon icon="solar:magnifer-bold-duotone" />{/if}筛选</button>
      </form>
    {/if}
    <p class="hint">共 {logTotal} 条</p>
    <div class="table-wrap">
      <table class="data-table table-cards">
        <thead><tr><th>时间</th><th>用户</th><th>来源</th><th>内容</th></tr></thead>
        <tbody>
          {#each logs as item (item.id)}
            <tr>
              <td data-label="时间">{time(item.createdAt)}</td>
              <td data-label="用户">{item.username ?? `用户 ${item.auId}`}</td>
              <td data-label="来源">{#if item.code}<span class="mono code">{item.code}</span>{:else}管理员 {item.admin} 发放{/if}{#if item.note}<br /><small class="subtle">{item.note}</small>{/if}</td>
              <td data-label="内容"><small class="contents-text">{item.items.map(describe).join("、")}</small></td>
            </tr>
          {:else}
            <tr><td colspan="4" class="subtle">{loading ? "加载中…" : "没有记录"}</td></tr>
          {/each}
        </tbody>
      </table>
    </div>
    {#if logPages > 1}
      <div class="pager"><button class="btn-sm" type="button" disabled={loading || logPage === 0} on:click={() => loadLogs(logPage - 1)}>上一页</button><span>{logPage + 1} / {logPages}</span><button class="btn-sm" type="button" disabled={loading || logPage + 1 >= logPages} on:click={() => loadLogs(logPage + 1)}>下一页</button></div>
    {/if}
  {/if}
</section>

<style lang="sass">
  .redeem
    display: grid
    gap: 14px
    padding: 20px 0
    min-width: 0

  h2, h3
    margin: 0

  h2
    font-size: 20px

  h3
    font-size: 1rem

  .toolbar, .head
    display: flex
    flex-wrap: wrap
    align-items: center
    justify-content: space-between
    gap: 12px

  .hint
    margin: 0
    opacity: 0.7

  .columns
    display: grid
    grid-template-columns: minmax(0, 1.2fr) minmax(0, 1fr)
    align-items: start
    gap: 14px

  .stack
    display: grid
    gap: 12px
    min-width: 0

  .fields
    display: grid
    grid-template-columns: repeat(auto-fit, minmax(150px, 1fr))
    align-items: start
    gap: 12px

  .chosen
    display: grid
    gap: 6px
    max-height: 300px
    margin: 0
    padding: 0
    overflow-y: auto
    list-style: none

    li
      display: flex
      align-items: center
      gap: 8px

  .copy
    display: grid
    flex: 1
    min-width: 0
    overflow-wrap: anywhere

    small
      color: var(--text-2)

  .search-row
    display: flex
    gap: 8px

    input
      flex: 1
      min-width: 0

  .actions
    display: flex
    flex-wrap: wrap
    align-items: center
    gap: 8px

    > span:first-child
      margin-right: auto

  .code
    white-space: nowrap

  .contents-text
    display: block
    min-width: 180px
    max-width: 320px
    white-space: normal
    overflow-wrap: anywhere

  .pager
    display: flex
    align-items: center
    justify-content: center
    gap: 12px

  @media (max-width: 1000px)
    .columns
      grid-template-columns: minmax(0, 1fr)
</style>
