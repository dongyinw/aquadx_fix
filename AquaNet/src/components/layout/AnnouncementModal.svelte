<!-- Popup announcement center: auto-opens for unread notices and can be reopened anytime from the header bell. -->
<script lang="ts">
  import Dialog from "../ui/Dialog.svelte"
  import Icon from "../ui/Icon.svelte"
  import {
    ALL_NOTICES,
    UNREAD_NOTICES,
    announcementModalOpen,
    closeAnnouncementModal,
    markAllNoticesRead,
    markNoticeRead,
    openAnnouncementModal,
    type NoticeItem,
  } from "../../libs/announcement"
  import type { AnnouncementLevel } from "../../libs/sdk"
  import { t } from "../../libs/i18n"

  /** Auto-popup is suppressed on auth pages so login isn't interrupted; users can still open it manually. */
  export let allowAutoOpen = true

  let autoOpenedSignature = ""

  $: unreadSignature = $UNREAD_NOTICES.map(n => n.key).join("|")
  $: if (allowAutoOpen && unreadSignature && unreadSignature !== autoOpenedSignature) {
    autoOpenedSignature = unreadSignature
    openAnnouncementModal()
  }

  let highestLevel: AnnouncementLevel = "info"
  $: highestLevel = $ALL_NOTICES.some(n => n.level === "danger")
    ? "danger"
    : $ALL_NOTICES.some(n => n.level === "warning")
      ? "warning"
      : "info"

  const icons: Record<AnnouncementLevel, string> = {
    info: "solar:bell-bing-bold-duotone",
    warning: "solar:danger-triangle-bold-duotone",
    danger: "solar:danger-circle-bold-duotone",
  }

  const levelLabels: Record<AnnouncementLevel, string> = {
    info: "公告",
    warning: "提醒",
    danger: "重要",
  }

  function confirmReadAndClose() {
    markAllNoticesRead()
    closeAnnouncementModal()
  }

  function formatTime(item: NoticeItem): string {
    if (item.updatedAt) return `更新于 ${item.updatedAt.slice(0, 16)}`
    if (item.startDate) return `${item.startDate.slice(0, 16)}`
    return ""
  }
</script>

{#if $announcementModalOpen && $ALL_NOTICES.length > 0}
  <Dialog size="md" on:close={closeAnnouncementModal}>
    <div slot="header" class="modal-head-custom {highestLevel}">
      <span class="head-icon {highestLevel}">
        <Icon icon={icons[highestLevel]} />
      </span>
      <div class="head-copy">
        <div class="head-title-row">
          <h2>{t("navigation.notice")}中心</h2>
          {#if $UNREAD_NOTICES.length > 0}
            <span class="badge accent">{$UNREAD_NOTICES.length} 条未读</span>
          {:else}
            <span class="badge primary">共 {$ALL_NOTICES.length} 条</span>
          {/if}
        </div>
        <p>服务器最新动态与重要通知，随时可在顶部铃铛重新查看</p>
      </div>
    </div>

    <div class="notice-stack" role="region" aria-label={t("navigation.notice")}>
      {#each $ALL_NOTICES as notice (notice.key)}
        <article class="notice-card {notice.level}" class:unread={notice.unread}>
          <header class="notice-top">
            <span class="level-pill {notice.level}">
              <Icon icon={icons[notice.level] ?? icons.info} />
              {levelLabels[notice.level] ?? levelLabels.info}
            </span>
            {#if notice.unread}
              <span class="new-pill"><i class="pulse-dot"></i>NEW</span>
            {/if}
            {#if formatTime(notice)}
              <span class="notice-time num">
                <Icon icon="solar:clock-circle-bold-duotone" />
                {formatTime(notice)}
              </span>
            {/if}
          </header>

          {#if notice.title}
            <h3 class="notice-title">{notice.title}</h3>
          {/if}
          <p class="notice-body">{notice.content}</p>

          {#if notice.unread && $ALL_NOTICES.length > 1}
            <div class="notice-card-foot">
              <button class="btn-ghost btn-sm" type="button" on:click={() => markNoticeRead(notice)}>
                <Icon icon="solar:check-read-bold-duotone" />标为已读
              </button>
            </div>
          {/if}
        </article>
      {/each}
    </div>

    <svelte:fragment slot="footer">
      {#if $UNREAD_NOTICES.length > 0}
        <button class="btn-ghost" type="button" on:click={closeAnnouncementModal}>稍后再看</button>
        <button class="btn-primary" type="button" data-autofocus on:click={confirmReadAndClose}>
          <Icon icon="solar:check-read-bold-duotone" />我知道了
        </button>
      {:else}
        <button class="btn-primary" type="button" data-autofocus on:click={closeAnnouncementModal}>
          {t("action.close")}
        </button>
      {/if}
    </svelte:fragment>
  </Dialog>
{/if}

<style lang="sass">
  .modal-head-custom
    display: flex
    align-items: center
    gap: 14px
    min-width: 0

  .head-icon
    display: grid
    place-items: center
    width: 44px
    height: 44px
    flex: 0 0 44px
    border-radius: var(--radius)
    border: 1px solid color-mix(in srgb, var(--primary) 36%, transparent)
    color: var(--primary)
    background: var(--primary-soft)
    box-shadow: 0 0 20px color-mix(in srgb, var(--primary) 26%, transparent)
    font-size: 1.4rem

    &.warning
      border-color: color-mix(in srgb, var(--warning) 42%, transparent)
      color: var(--warning)
      background: var(--warning-soft)
      box-shadow: 0 0 20px color-mix(in srgb, var(--warning) 26%, transparent)

    &.danger
      border-color: color-mix(in srgb, var(--danger) 44%, transparent)
      color: var(--danger)
      background: var(--danger-soft)
      box-shadow: 0 0 22px color-mix(in srgb, var(--danger) 30%, transparent)

  .head-copy
    display: grid
    gap: 3px
    min-width: 0

    h2
      margin: 0
      font-size: 1.16rem
      line-height: 1.25

    p
      margin: 0
      color: var(--text-2)
      font-size: 0.82rem

  .head-title-row
    display: flex
    align-items: center
    gap: 8px
    flex-wrap: wrap

  .notice-stack
    display: grid
    gap: 12px

  .notice-card
    position: relative
    display: grid
    gap: 8px
    padding: 16px 18px
    border: 1px solid var(--border)
    border-radius: var(--radius-lg)
    background: var(--surface-2)
    box-shadow: inset 3px 0 0 var(--primary), var(--glass-highlight)
    transition: border-color 0.2s ease, background-color 0.2s ease

    &.unread
      border-color: color-mix(in srgb, var(--primary) 34%, var(--border))
      background: linear-gradient(135deg, color-mix(in srgb, var(--primary) 10%, var(--surface-2)), var(--surface-2))

    &.warning
      box-shadow: inset 3px 0 0 var(--warning), var(--glass-highlight)

      &.unread
        border-color: color-mix(in srgb, var(--warning) 40%, var(--border))
        background: linear-gradient(135deg, color-mix(in srgb, var(--warning) 11%, var(--surface-2)), var(--surface-2))

    &.danger
      box-shadow: inset 3px 0 0 var(--danger), var(--glass-highlight)

      &.unread
        border-color: color-mix(in srgb, var(--danger) 44%, var(--border))
        background: linear-gradient(135deg, color-mix(in srgb, var(--danger) 12%, var(--surface-2)), var(--surface-2))

  .notice-top
    display: flex
    align-items: center
    gap: 8px
    flex-wrap: wrap

  .level-pill
    display: inline-flex
    align-items: center
    gap: 5px
    padding: 2px 9px
    border-radius: var(--radius-full)
    color: var(--primary-soft-text)
    background: var(--primary-soft)
    font-size: 0.74rem
    font-weight: 700

    &.warning
      color: var(--warning)
      background: var(--warning-soft)

    &.danger
      color: var(--danger)
      background: var(--danger-soft)

  .new-pill
    display: inline-flex
    align-items: center
    gap: 5px
    padding: 2px 8px
    border-radius: var(--radius-full)
    color: var(--accent)
    background: var(--accent-soft)
    font-size: 0.7rem
    font-weight: 700
    letter-spacing: 0.06em

  .pulse-dot
    width: 6px
    height: 6px
    border-radius: 50%
    background: var(--accent)
    box-shadow: 0 0 8px var(--accent)

  .notice-time
    display: inline-flex
    align-items: center
    gap: 4px
    margin-left: auto
    color: var(--text-3)
    font-size: 0.75rem

  .notice-title
    margin: 2px 0 0
    color: var(--text)
    font-size: 1rem
    font-weight: 700

  .notice-body
    margin: 0
    color: var(--text-2)
    font-size: 0.9rem
    line-height: 1.65
    white-space: pre-line
    overflow-wrap: anywhere

  .notice-card-foot
    display: flex
    justify-content: flex-end
    margin-top: 2px
</style>
