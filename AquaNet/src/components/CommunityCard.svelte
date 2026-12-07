<!-- Svelte 4.2.11 -->

<script lang="ts">
  import Icon from "./ui/Icon.svelte";

  export let color: string = '179, 198, 255'
  export let icon: string
  export let href: string
</script>

<a class="action-card" style="--card-color: {color}" {href} role="button" tabindex="0" on:keydown>
  <slot/>

  <div class="icon">
    <Icon icon={icon} />
  </div>
</a>

<style lang="sass">
  @use '../vars'

  .action-card
    overflow: hidden
    display: block
    padding: 1.15rem
    border: 1px solid rgba(var(--card-color), 0.24)
    border-radius: var(--radius-lg)
    box-shadow: var(--shadow-sm)
    backdrop-filter: blur(var(--glass-blur))
    -webkit-backdrop-filter: blur(var(--glass-blur))
    transition: vars.$transition
    cursor: pointer
    position: relative
    background: linear-gradient(135deg, var(--surface) 20%, rgba(var(--card-color), 0.16) 100%)
    color: var(--text)

    &:hover
      border-color: rgba(var(--card-color), 0.58)
      box-shadow: var(--shadow-md), 0 0 24px rgba(var(--card-color), 0.28)
      transform: translateY(-2px)
      text-decoration: none

    :global(span)
      font-size: 1.15rem
      font-weight: 700
      display: block
      margin-bottom: 0.4rem
      color: color-mix(in srgb, rgb(var(--card-color)) 55%, var(--text))

    .icon
      position: absolute
      display: flex
      color: rgba(var(--card-color), 0.38)
      font-size: 4rem
      right: 0
      bottom: 0
      padding: .5rem
      transition: all 0.2s ease
      pointer-events: none
      mask-image: linear-gradient(45deg, transparent 30%, rgba(255,255,255,0.5) 70%, white 100%)
      opacity: 0.85

      @media (max-width: vars.$w-mobile)
        opacity: 0.6
</style>
