<!-- Players exchange a redeem code for collectables here. -->
<script lang="ts">
  import { onMount } from "svelte"
  import Icon from "../components/ui/Icon.svelte"
  import PageHeader from "../components/ui/PageHeader.svelte"
  import Spinner from "../components/ui/Spinner.svelte"
  import { REDEEM, USER } from "../libs/sdk"
  import type { GrantItem, RedeemHistoryEntry } from "../libs/sdk"
  import { FEATURE_FLAGS } from "../libs/features"
  import { errorMessage, toast } from "../libs/toast"
  import { kindName } from "../libs/redeem"

  // A link like /redeem?code=XXXX fills in the code; the player still has to confirm.
  let code = new URLSearchParams(location.search).get("code") ?? ""
  let busy = false
  let error = ""
  let received: GrantItem[] = []
  let history: RedeemHistoryEntry[] = []
  let loading = true

  const time = (ms: number) => new Date(ms).toLocaleString("zh-CN", { hour12: false })

  async function loadHistory() {
    try { history = await REDEEM.history() } catch (e) { toast.error(errorMessage(e)) } finally { loading = false }
  }

  async function submit() {
    if (busy || !code.trim()) return
    busy = true
    error = ""
    received = []
    try {
      received = (await REDEEM.use(code.trim())).items
      code = ""
      toast.success("兑换成功")
      await loadHistory()
    } catch (e) { error = errorMessage(e) } finally { busy = false }
  }

  onMount(() => {
    USER.ensureLoggedIn()
    void loadHistory()
  })
</script>

<main class="page redeem-page">
  <PageHeader eyebrow="maimai DX" title="兑换码" description="输入兑换码，领取舞萌 DX 收藏品。" />

  {#if !$FEATURE_FLAGS.redeem}
    <div class="alert alert-danger" role="status"><Icon icon="solar:danger-triangle-bold-duotone" /><p>管理员暂时关闭了兑换码功能，现在不能兑换。</p></div>
  {/if}

  <section class="card">
    <form class="row" on:submit|preventDefault={submit}>
      <label class="field"><span class="field-label">兑换码</span>
        <input class="mono" bind:value={code} maxlength="64" placeholder="XXXX-XXXX-XXXX-XXXX" autocomplete="off" autocapitalize="characters" spellcheck="false" />
      </label>
      <button class="btn-primary" type="submit" disabled={busy || !code.trim() || !$FEATURE_FLAGS.redeem}>{#if busy}<Spinner />{:else}<Icon icon="solar:gift-bold-duotone" />{/if}兑换</button>
    </form>
    <p class="subtle note">每个兑换码每个账号只能使用一次。请先在机台上登出再兑换，下次登录游戏后生效。</p>
    {#if error}<div class="alert alert-danger" role="alert"><Icon icon="solar:danger-triangle-bold-duotone" /><p>{error}</p></div>{/if}
  </section>

  {#if received.length}
    <section class="card" role="status">
      <div class="card-header"><div><h3>你获得了</h3></div></div>
      <ul class="items">
        {#each received as item (`${item.kind}/${item.id}`)}
          <li><span class="badge">{kindName(item.kind)}</span><strong>{item.name ?? `ID ${item.id}`}</strong>{#if item.amount > 1}<span>× {item.amount}</span>{/if}{#if item.alreadyOwned}<small class="subtle">已拥有</small>{/if}</li>
        {/each}
      </ul>
    </section>
  {/if}

  <section class="card">
    <div class="card-header"><div><h3>领取记录</h3></div></div>
    <ul class="history">
      {#each history as entry (entry.id)}
        <li>
          <small class="subtle">{time(entry.createdAt)} · {#if entry.code}<span class="mono">{entry.code}</span>{:else}管理员发放{/if}</small>
          <span>{entry.items.map(item => `${kindName(item.kind)}「${item.name ?? `ID ${item.id}`}」${item.amount > 1 ? ` × ${item.amount}` : ""}`).join("、")}</span>
        </li>
      {:else}
        <li class="subtle">{loading ? "加载中…" : "还没有领取过"}</li>
      {/each}
    </ul>
  </section>
</main>

<style lang="sass">
  .redeem-page
    display: grid
    gap: 16px

  .row
    display: flex
    flex-wrap: wrap
    align-items: flex-end
    gap: 12px

    .field
      flex: 1
      min-width: 220px

  .note
    margin: 10px 0 0

  .alert
    margin-top: 12px

  .items, .history
    display: grid
    gap: 10px
    margin: 0
    padding: 0
    list-style: none
    overflow-wrap: anywhere

  .items li
    display: flex
    flex-wrap: wrap
    align-items: center
    gap: 8px

  .history li
    display: grid
    gap: 2px
</style>
