<!-- maimai DX (SDGB) login QR code: valid for 10 minutes, works only on cabinets connected to MikuNet. -->
<script lang="ts">
  import { createEventDispatcher, onDestroy, onMount } from "svelte"
  import Dialog from "./ui/Dialog.svelte"
  import Icon from "./ui/Icon.svelte"
  import Spinner from "./ui/Spinner.svelte"
  import { MAI2_QR } from "../libs/sdk"
  import type { Mai2QrCode } from "../libs/sdk"
  import { errorMessage } from "../libs/toast"

  const dispatch = createEventDispatcher<{ close: void }>()

  let code: Mai2QrCode | null = null
  let loading = false
  let error = ""
  let now = Date.now()
  let timer: ReturnType<typeof setInterval> | undefined

  $: left = code ? Math.max(0, Math.floor((code.expiresAt - now) / 1000)) : 0
  $: expired = !!code && left <= 0
  $: countdown = `${Math.floor(left / 60)}:${String(left % 60).padStart(2, "0")}`
  $: svgUrl = code ? `data:image/svg+xml;charset=utf-8,${encodeURIComponent(code.svg)}` : ""

  async function refresh() {
    loading = true
    error = ""
    try {
      code = await MAI2_QR.create()
      // Count down against the server's expiry, corrected for this device's clock.
      code = { ...code, expiresAt: Date.now() + code.ttlSeconds * 1000 }
      now = Date.now()
    } catch (e) {
      error = errorMessage(e)
    } finally {
      loading = false
    }
  }

  onMount(() => {
    refresh()
    timer = setInterval(() => now = Date.now(), 1000)
  })
  onDestroy(() => clearInterval(timer))
</script>

<Dialog title="舞萌 DX 扫码登录" description="在机台的二维码读取处出示此二维码即可登录" size="sm" on:close={() => dispatch("close")}>
  <div class="qr-login">
    <div class="code" class:expired>
      {#if code}
        <img src={svgUrl} alt="登录二维码" draggable="false" />
        {#if expired}
          <button class="overlay" type="button" on:click={refresh} disabled={loading}>
            {#if loading}<Spinner />{:else}<Icon icon="solar:refresh-bold" />{/if}
            <span>二维码已过期，点击刷新</span>
          </button>
        {/if}
      {:else if loading}
        <Spinner />
      {:else}
        <p class="error">{error || "无法生成二维码"}</p>
      {/if}
    </div>

    {#if code && !expired}
      <p class="timer"><Icon icon="solar:clock-circle-bold-duotone" />{countdown} 后失效</p>
    {/if}

    <div class="notice">
      <Icon icon="solar:info-circle-bold-duotone" />
      <div>
        <strong>此二维码仅限在连接 MikuNet 的机台登录。</strong>
        <span>有效期 10 分钟，过期后需重新生成；生成新的二维码后，旧的会立即失效。请勿截图分享给他人，持有二维码的人可以用你的账号游玩。</span>
      </div>
    </div>

    <div class="actions">
      <button class="btn-ghost" type="button" on:click={refresh} disabled={loading}>
        {#if loading}<Spinner />{:else}<Icon icon="solar:refresh-bold" />{/if}重新生成
      </button>
      <button class="btn-primary" type="button" on:click={() => dispatch("close")}>完成</button>
    </div>
  </div>
</Dialog>

<style lang="sass">
  .qr-login
    display: grid
    gap: 14px
    justify-items: center

  .code
    position: relative
    display: grid
    place-items: center
    width: min(280px, 72vw)
    aspect-ratio: 1
    border-radius: 16px
    background: #fff
    overflow: hidden

    img
      width: 100%
      height: 100%
      image-rendering: pixelated

    &.expired img
      filter: blur(3px)
      opacity: 0.35

    .error
      padding: 16px
      color: #c0392b
      text-align: center

  .overlay
    position: absolute
    inset: 0
    display: grid
    place-content: center
    justify-items: center
    gap: 8px
    border: 0
    background: transparent
    color: #222
    font-weight: 600
    cursor: pointer

  .timer
    display: inline-flex
    align-items: center
    gap: 6px
    margin: 0
    color: var(--text-2)
    font-variant-numeric: tabular-nums

  .notice
    display: flex
    gap: 10px
    width: 100%
    padding: 12px 14px
    border-radius: 12px
    background: var(--surface-2)
    font-size: 0.88rem
    line-height: 1.6

    div
      display: grid
      gap: 4px

    span
      color: var(--text-2)

  .actions
    display: flex
    gap: 10px
    justify-content: flex-end
    width: 100%
</style>
