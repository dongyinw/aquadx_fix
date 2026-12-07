<script lang="ts">
  import { t } from "../libs/i18n";
  import { type ParsedComposition, fmtAchievement } from "../libs/scoring";
  import { coverNotFound } from "../libs/ui";

  export let p: ParsedComposition
</script>

<div class="song">
  <img src={p.img} alt="" loading="lazy" on:error={coverNotFound} />
  <div class="info">
    <div class="first-line">
      <span class="title truncate" title={p.name ?? ""}>{p.name ?? t("UserHome.UnknownSong")}</span>
      <span class={`lv level-${p.diffId === 10 ? 3 : p.diffId}`}>{p.difficulty ?? '-'}</span>
    </div>
    <div class="second-line">
      <span class="score">
        <span class={`rank-${p.rank[0]} rank-text`}>{p.rank.replace("p", "+")}</span>
        <span class="num">{fmtAchievement(p.score)}%</span>
      </span>
      {#if p.ratingChange !== undefined}
        <span class="rating num">{p.ratingChange}</span>
      {/if}
    </div>
  </div>
</div>

<style lang="sass">
  @use "../vars"

  .song
    display: flex
    align-items: center
    gap: 12px
    min-width: 0
    padding: 9px 11px 9px 9px
    border: 1px solid var(--border)
    border-radius: var(--radius)
    background: var(--surface)
    backdrop-filter: blur(16px)
    -webkit-backdrop-filter: blur(16px)
    box-shadow: var(--shadow-sm)
    transition: vars.$transition

    &:hover
      border-color: color-mix(in srgb, var(--primary) 42%, var(--border-strong))
      background: var(--surface-hover)
      box-shadow: var(--shadow-md), 0 0 18px color-mix(in srgb, var(--primary) 14%, transparent)
      transform: translateY(-2px)

      img
        transform: scale(1.06)

    img
      width: 54px
      height: 54px
      flex: 0 0 54px
      border-radius: var(--radius-sm)
      object-fit: cover
      transition: transform 0.22s var(--ease)

  .info
    display: grid
    flex: 1
    gap: 5px
    min-width: 0

  .first-line, .second-line
    display: flex
    align-items: center
    justify-content: space-between
    gap: 8px

  .title
    font-size: 0.9rem
    font-weight: 600

  .score
    display: flex
    align-items: baseline
    gap: 8px
    font-size: 0.88rem

  .rank-text
    min-width: 34px
    font-weight: 700

  .rating
    padding: 2px 9px
    border: 1px solid color-mix(in srgb, var(--primary) 30%, transparent)
    border-radius: var(--radius-full)
    color: var(--primary-soft-text)
    background: var(--primary-soft)
    font-size: 0.78rem
    font-weight: 700
</style>
