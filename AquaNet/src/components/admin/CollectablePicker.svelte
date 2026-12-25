<!-- Choose one collectable: search the game's list by name or condition, or type any id. -->
<script lang="ts">
  import { createEventDispatcher, onDestroy, onMount } from "svelte"
  import Icon from "../ui/Icon.svelte"
  import Spinner from "../ui/Spinner.svelte"
  import { REDEEM } from "../../libs/sdk"
  import type { Collectable, GrantItem } from "../../libs/sdk"
  import { ITEM_KINDS, TICKET } from "../../libs/redeem"
  import { errorMessage, toast } from "../../libs/toast"

  /** What the button next to a found item does. */
  export let action = "添加"
  export let icon = "solar:add-circle-bold"
  export let busy = false

  const dispatch = createEventDispatcher<{ pick: GrantItem }>()
  let kind = 3
  let query = ""
  let customId = ""
  let amount = 1
  let items: Collectable[] = []
  let total = 0
  let loading = false
  let request = 0
  let timer: ReturnType<typeof setTimeout>

  $: idOk = /^\d{1,9}$/.test(customId.trim())
  $: amountOk = kind !== TICKET || (Number.isInteger(amount) && amount >= 1 && amount <= 1000000)

  async function load() {
    const current = ++request
    loading = true
    try {
      const result = await REDEEM.collectables(kind, query.trim())
      if (current !== request) return
      items = result.items
      total = result.total
    } catch (e) {
      if (current === request) toast.error(errorMessage(e))
    } finally {
      if (current === request) loading = false
    }
  }

  function typed() {
    clearTimeout(timer)
    timer = setTimeout(load, 300)
  }

  const pick = (id: number, name: string | null) => dispatch("pick", { kind, id, name, amount: kind === TICKET ? amount : 1 })

  function pickCustom() {
    if (!idOk || !amountOk) return
    const id = Number(customId.trim())
    pick(id, items.find(item => item.id === id)?.name ?? null)
    customId = ""
  }

  onMount(load)
  onDestroy(() => clearTimeout(timer))
</script>

<div class="picker">
  <div class="inputs">
    <label class="field"><span class="field-label">类型</span>
      <select bind:value={kind} on:change={load}>{#each ITEM_KINDS as item (item.id)}<option value={item.id}>{item.label}</option>{/each}</select>
    </label>
    <label class="field grow"><span class="field-label">搜索</span>
      <input type="search" placeholder="名称、获取条件或 ID" bind:value={query} on:input={typed} autocomplete="off" />
    </label>
    {#if kind === TICKET}
      <label class="field amount"><span class="field-label">数量</span><input type="number" min="1" max="1000000" step="1" bind:value={amount} /></label>
    {/if}
  </div>

  <ul class="results" aria-label="搜索结果">
    {#each items as item (item.id)}
      <li>
        <span class="copy"><strong>{item.name || "（无名）"}</strong><small>ID {item.id}{#if item.genre} · {item.genre}{/if}{#if item.condition} · {item.condition}{/if}</small></span>
        <button class="btn-ghost btn-sm" type="button" disabled={busy || !amountOk} on:click={() => pick(item.id, item.name)}><Icon {icon} />{action}</button>
      </li>
    {:else}
      <li class="subtle">{loading ? "加载中…" : "没有找到，可以在下面直接填写 ID"}</li>
    {/each}
  </ul>
  <small class="subtle">{#if loading}<Spinner />{/if}共 {total} 项{#if total > items.length}，只显示前 {items.length} 项，请输入关键字缩小范围{/if}</small>

  <form class="custom" on:submit|preventDefault={pickCustom}>
    <label class="field grow"><span class="field-label">自定义 ID（列表里没有的也可以）</span>
      <input inputmode="numeric" placeholder="例如 550101" bind:value={customId} autocomplete="off" />
    </label>
    <button type="submit" disabled={busy || !idOk || !amountOk}><Icon {icon} />{action}</button>
  </form>
</div>

<style lang="sass">
  .picker
    display: grid
    gap: 10px
    min-width: 0

  .inputs, .custom
    display: flex
    flex-wrap: wrap
    align-items: flex-end
    gap: 10px

  .grow
    flex: 1
    min-width: 180px

  .amount
    width: 110px

  .results
    display: grid
    max-height: 320px
    margin: 0
    padding: 0
    overflow-y: auto
    list-style: none
    border: 1px solid var(--border)
    border-radius: var(--radius)

    li
      display: flex
      align-items: center
      gap: 10px
      padding: 8px 12px

      & + li
        border-top: 1px solid var(--border)

  .copy
    display: grid
    flex: 1
    min-width: 0

    strong
      font-size: 0.9rem

    strong, small
      overflow-wrap: anywhere

    small
      color: var(--text-2)
</style>
