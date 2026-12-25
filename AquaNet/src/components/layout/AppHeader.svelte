<script lang="ts">
  import { tick } from "svelte"
  import Icon from "../ui/Icon.svelte"
  import UserMenu from "./UserMenu.svelte"
  import { t } from "../../libs/i18n"
  import { theme, toggleTheme } from "../../libs/theme"
  import { currentLocation } from "../../libs/router"
  import { ALL_NOTICES, UNREAD_NOTICES, openAnnouncementModal } from "../../libs/announcement"
  import type { MikuNetUser } from "../../libs/generalTypes"
  import { isActive, type NavItem } from "./nav"

  export let me: MikuNetUser | undefined
  export let loggedIn: boolean
  export let items: NavItem[]
  /** Auth pages only show the brand, notice bell (if any), and theme toggle. */
  export let minimal = false

  const GAP = 4
  let available = 0
  let rulerWidth = 0
  let ruler: HTMLDivElement | undefined
  let shown: NavItem[] = items
  let hidden: NavItem[] = []
  let open = false
  let more: HTMLDivElement | undefined
  let moreButton: HTMLButtonElement | undefined

  /** Moves the last entries into the "more" menu until the rest fits. Pinned entries stay. */
  function fit(items: NavItem[], available: number) {
    const widths = ruler ? [...ruler.children].map(child => child.getBoundingClientRect().width + GAP) : []
    // Not laid out: the small-screen layout uses the tab bar instead.
    if (!available || widths.length !== items.length + 1) return new Set<NavItem>()
    const out = new Set<NavItem>()
    let used = widths.slice(0, -1).reduce((sum, width) => sum + width, 0) - GAP
    if (used <= available) return out
    used += widths[items.length]
    for (let i = items.length - 1; i >= 0 && used > available; i--) {
      if (items[i].pinned) continue
      out.add(items[i])
      used -= widths[i]
    }
    return out
  }

  async function layout(items: NavItem[], available: number, _rulerWidth: number) {
    // The ruler has to show the new entries before it is read.
    await tick()
    const out = fit(items, available)
    shown = items.filter(item => !out.has(item))
    hidden = items.filter(item => out.has(item))
    if (!hidden.length) open = false
  }
  $: void layout(items, available, rulerWidth)
  $: $currentLocation, open = false

  function onWindowClick(e: MouseEvent) {
    if (open && !more?.contains(e.target as Node)) open = false
  }

  function onKeydown(e: KeyboardEvent) {
    if (e.key === "Escape" && open) {
      open = false
      moreButton?.focus()
    }
  }
</script>

<svelte:window on:click={onWindowClick} on:keydown={onKeydown} />

<header class="app-header">
  <div class="inner">
    <a class="brand" href={loggedIn ? "/home" : "/"} aria-label="MikuNet">
      <span class="brand-orb">
        <img src="/assets/branding/mikunet-icon.webp" alt="" width="32" height="32" />
      </span>
      <span class="brand-name">MikuNet</span>
    </a>

    {#if !minimal}
      <nav class="primary-nav" aria-label={t("navigation.main")} bind:clientWidth={available}>
        <!-- Never shown: tells how wide each entry is, whether or not it currently fits. -->
        <div class="measure" aria-hidden="true" bind:this={ruler} bind:clientWidth={rulerWidth}>
          {#each items as item (item.href)}<span class="entry active"><Icon icon={item.icon} /><span>{item.label}</span></span>{/each}
          <span class="entry active"><Icon icon="solar:hamburger-menu-bold-duotone" /><span>{t("navigation.more")}</span></span>
        </div>
        {#each shown as item (item.href)}
          {@const active = isActive($currentLocation, item)}
          <a class="entry" href={item.href} class:active aria-current={active ? "page" : undefined}>
            <Icon icon={item.icon} />
            <span>{item.label}</span>
          </a>
        {/each}
        {#if hidden.length}
          <div class="more" bind:this={more}>
            <button class="entry" class:active={hidden.some(item => isActive($currentLocation, item))} type="button" bind:this={moreButton}
                    aria-expanded={open} aria-controls="more-menu" on:click={() => open = !open}>
              <Icon icon="solar:hamburger-menu-bold-duotone" />
              <span>{t("navigation.more")}</span>
            </button>
            {#if open}
              <div id="more-menu" class="more-menu">
                {#each hidden as item (item.href)}
                  {@const active = isActive($currentLocation, item)}
                  <a class="entry" href={item.href} class:active aria-current={active ? "page" : undefined}><Icon icon={item.icon} /><span>{item.label}</span></a>
                {/each}
              </div>
            {/if}
          </div>
        {/if}
      </nav>
    {/if}

    <div class="actions">
      {#if $ALL_NOTICES.length > 0}
        <button class="btn-ghost btn-icon notice-btn" class:has-unread={$UNREAD_NOTICES.length > 0} type="button"
                on:click={openAnnouncementModal} aria-label={t("navigation.notice")}
                title={$UNREAD_NOTICES.length > 0 ? `${t("navigation.notice")} (${$UNREAD_NOTICES.length} 条未读)` : t("navigation.notice")}>
          <Icon icon="solar:bell-bing-bold-duotone" />
          {#if $UNREAD_NOTICES.length > 0}
            <span class="unread-badge num">{$UNREAD_NOTICES.length > 9 ? "9+" : $UNREAD_NOTICES.length}</span>
          {/if}
        </button>
      {/if}
      <button class="btn-ghost btn-icon theme-btn" type="button" on:click={toggleTheme}
              aria-label={t("theme.toggle")} title={$theme === "dark" ? t("theme.light") : t("theme.dark")}>
        <Icon icon={$theme === "dark" ? "solar:sun-2-bold-duotone" : "solar:moon-stars-bold-duotone"} />
      </button>
      {#if !minimal}
        {#if me}
          <div class="desktop-only"><UserMenu {me} /></div>
        {:else if !loggedIn}
          <a class="btn btn-primary btn-sm" href="/">{t("navigation.login")}</a>
        {:else}
          <span class="avatar-skeleton skeleton desktop-only"></span>
        {/if}
      {/if}
    </div>
  </div>
</header>

<style lang="sass">
  @use "../../vars"

  .app-header
    position: sticky
    top: 0
    z-index: 50
    border-bottom: 1px solid var(--border)
    background: var(--glass)
    backdrop-filter: blur(22px) saturate(1.6)
    -webkit-backdrop-filter: blur(22px) saturate(1.6)
    box-shadow: 0 8px 32px rgba(0, 0, 0, 0.22)

    &::after
      content: ""
      position: absolute
      right: 0
      bottom: -1px
      left: 0
      height: 1px
      pointer-events: none
      background: linear-gradient(90deg, transparent 5%, color-mix(in srgb, var(--primary) 55%, transparent) 32%, color-mix(in srgb, var(--accent) 42%, transparent) 68%, transparent 95%)
      opacity: 0.7

  .inner
    display: flex
    align-items: center
    gap: 20px
    max-width: var(--page-max)
    height: var(--nav-height)
    margin: 0 auto
    padding: 0 24px

  .brand
    display: inline-flex
    align-items: center
    gap: 10px
    flex: 0 0 auto
    color: var(--text)
    font-family: var(--font-brand)
    font-size: 1.14rem
    font-weight: 700
    letter-spacing: 0.02em
    text-decoration: none
    transition: transform 0.2s var(--ease)

    &:hover
      color: var(--text)
      text-decoration: none
      transform: translateY(-1px)

      .brand-orb
        box-shadow: 0 0 18px var(--primary-glow)

  .brand-orb
    display: grid
    place-items: center
    width: 36px
    height: 36px
    border-radius: 50%
    border: 1px solid color-mix(in srgb, var(--primary) 40%, transparent)
    background: var(--primary-soft)
    box-shadow: 0 0 14px color-mix(in srgb, var(--primary) 24%, transparent)
    transition: box-shadow 0.22s ease

    img
      width: 30px
      height: 30px
      border-radius: 50%
      object-fit: contain

  .brand-name
    background: linear-gradient(95deg, var(--text) 20%, var(--primary-soft-text) 100%)
    -webkit-background-clip: text
    background-clip: text
    color: transparent

  .primary-nav
    display: flex
    align-items: center
    gap: 4px
    position: relative
    flex: 1
    min-width: 0

    .entry
      position: relative
      display: inline-flex
      align-items: center
      gap: 6px
      flex: 0 0 auto
      padding: 7px 12px
      border: 1px solid transparent
      border-radius: var(--radius-sm)
      background: none
      box-shadow: none
      color: var(--text-2)
      font-size: 0.88rem
      font-weight: 500
      text-decoration: none
      white-space: nowrap
      transition: vars.$transition

      :global(svg)
        font-size: 1.05rem
        opacity: 0.78
        transition: color 0.2s ease, opacity 0.2s ease

      &:hover
        color: var(--text)
        border-color: var(--border)
        background: var(--surface-2)

        :global(svg)
          opacity: 1

      &.active
        border-color: color-mix(in srgb, var(--primary) 34%, transparent)
        color: var(--primary-soft-text)
        background: var(--primary-soft)
        box-shadow: 0 0 16px color-mix(in srgb, var(--primary) 18%, transparent)
        font-weight: 600

        :global(svg)
          color: var(--primary)
          opacity: 1

  .measure
    position: absolute
    display: flex
    width: max-content
    height: 0
    overflow: hidden
    visibility: hidden
    pointer-events: none

  .more
    position: relative
    flex: 0 0 auto

  .more-menu
    position: absolute
    top: calc(100% + 10px)
    right: 0
    z-index: 60
    display: grid
    gap: 4px
    min-width: 170px
    padding: 8px
    border: 1px solid var(--border-strong)
    border-radius: var(--radius-lg)
    background: var(--surface-solid, var(--glass-strong))
    backdrop-filter: blur(26px) saturate(1.5)
    -webkit-backdrop-filter: blur(26px) saturate(1.5)
    box-shadow: var(--shadow-lg)

  .actions
    display: flex
    align-items: center
    gap: 6px
    margin-left: auto

  .notice-btn
    position: relative
    color: var(--text-2)

    &.has-unread
      color: var(--primary)
      border-color: color-mix(in srgb, var(--primary) 32%, transparent)
      background: var(--primary-soft)

      &::before
        content: ""
        position: absolute
        inset: -2px
        border-radius: inherit
        border: 1px solid var(--primary)
        opacity: 0.5
        animation: pulse-ring 2.2s cubic-bezier(0.2, 0.8, 0.2, 1) infinite
        pointer-events: none

  .unread-badge
    position: absolute
    top: -3px
    right: -3px
    display: inline-grid
    place-items: center
    min-width: 17px
    height: 17px
    padding: 0 4px
    border-radius: 999px
    color: #fff
    background: linear-gradient(135deg, var(--accent), #ff3377)
    box-shadow: 0 0 10px var(--accent-glow)
    font-size: 0.65rem
    font-weight: 700
    line-height: 1

  .theme-btn
    color: var(--text-2)

  .avatar-skeleton
    width: 120px
    height: 32px
    border-radius: var(--radius-full)

  @media (max-width: vars.$w-tablet)
    .inner
      padding: 0 14px

    .primary-nav, .desktop-only
      display: none
</style>
